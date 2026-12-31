package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.ime.OpalDeskImeChannel
import android.view.InputDevice
import android.view.MotionEvent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.DesktopRenderGrant
import io.github.lengsukq.opaldesk.DesktopSessionCoordinator
import io.github.lengsukq.opaldesk.injectNativeWindowMotionOneway
import io.github.lengsukq.opaldesk.protocol.CompositorScene
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.ui.*
import kotlin.math.abs

internal val LocalPaneLink = staticCompositionLocalOf<PaneLink?> { null }

internal fun samePaneUser(users: List<Int>) = users.size == 2 && users.first() >= 0 && users.first() == users.last()

internal data class LinkPolicy(val scroll: Boolean = false, val tap: Boolean = false) {
    fun acceptsTap(elapsed: Long, distance: Float, slop: Int) = tap && elapsed in 0..250 && distance < slop
    fun scrollUnits(dy: Float, height: Int) = if (scroll && height > 0 && dy.isFinite())
        (dy * 12f / height).coerceIn(-4f, 4f) else 0f
}

/** A link is tied to one verified pair. A scroll never sends a contact to the peer.
 * A tap is emitted only after a completed short single-finger gesture. */
internal class PaneLink(
    private val grant: DesktopRenderGrant, private val pair: List<StageFrameIdentity>,
    private val focus: Int, val policy: LinkPolicy,
    private val editing: () -> Boolean,
) {
    private val memberIds = pair.map { it.windowId }
    @Volatile private var enabled = true
    private var source = 0
    private var start = 0L
    private var x = 0f
    private var y = 0f
    private var last = 0f
    private var distance = 0f
    private var allowTap = false

    fun pauseTaps() { allowTap = false }

    fun stop() { enabled = false; source = 0 }

    fun matches(scene: CompositorScene, ids: List<Int>) = enabled && DesktopSessionCoordinator.isCurrent(grant) &&
        scene.focusedWindow?.windowId == focus && ids.size == 2 && memberIds == ids &&
        samePaneUser(scene.visibleWindows.filter { it.windowId in ids }.map { it.userId }) &&
        pair.all { id -> scene.visibleWindows.any { it.windowId == id.windowId && !it.isFullscreen &&
            StageFrameIdentity.active(it) == id } }

    fun forward(win: CompositorWindow, event: MotionEvent, width: Int, height: Int, slop: Int) {
        if (!enabled || width < 2 || height < 2 || win.windowId !in memberIds) return
        val scene = BridgeClient.sceneFlow.value
        if (!event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) || event.pointerCount != 1 ||
            event.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER || event.flags and MotionEvent.FLAG_CANCELED != 0 ||
            !matches(scene, memberIds) || event.x !in 0f..width.toFloat() || event.y !in 0f..height.toFloat()) {
            source = 0
            return
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            source = if (source == 0 && win.windowId == focus) focus else 0
            allowTap = policy.tap && !editing()
            start = event.downTime
            x = event.x
            y = event.y
            last = y
            distance = 0f
            return
        }
        if (source != win.windowId || start != event.downTime) return
        val peerId = memberIds.single { it != source }
        val peer = scene.visibleWindows.firstOrNull { it.windowId == peerId } ?: return
        distance = maxOf(distance, kotlin.math.hypot(event.x - x, event.y - y))
        fun send(action: Int, scroll: Float = 0f) {
            val copy = MotionEvent.obtainNoHistory(event)
            try {
                copy.action = action
                if (action == MotionEvent.ACTION_SCROLL) {
                    val coords = MotionEvent.PointerCoords().apply {
                        this.x = width * .5f
                        this.y = height * .5f
                        setAxisValue(MotionEvent.AXIS_VSCROLL, scroll)
                    }
                    val props = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE }
                    val wheel = MotionEvent.obtain(start, event.eventTime, action, 1, arrayOf(props), arrayOf(coords),
                        0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0)
                    try { inject(peer, wheel, width, height) } finally { wheel.recycle() }
                } else inject(peer, copy, width, height)
            } finally { copy.recycle() }
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (distance < slop) return
                if (abs(event.x - x) > abs(event.y - y)) { source = 0; return }
                val units = policy.scrollUnits(event.y - last, height)
                last = event.y
                if (units != 0f) send(MotionEvent.ACTION_SCROLL, units)
            }
            MotionEvent.ACTION_UP -> {
                source = 0
                if (allowTap && !editing() && policy.acceptsTap(event.eventTime - start, distance, slop)) {
                    send(MotionEvent.ACTION_DOWN)
                    send(MotionEvent.ACTION_UP)
                }
            }
            else -> source = 0
        }
    }

    private fun inject(peer: CompositorWindow, event: MotionEvent, width: Int, height: Int) {
        val tapStart = event.actionMasked == MotionEvent.ACTION_DOWN
        BridgeClient.injectNativeWindowMotionOneway(peer, event, width, height, 0, grant,
            stillAllowed = { (!tapStart || !editing()) && matches(BridgeClient.sceneFlow.value, memberIds) })
    }
}

@Composable
internal fun BoxScope.LinkControls(ui: WorkspaceUiState, layout: MultitaskLayout, scene: CompositorScene) {
    val state = ui.multitask
    val current = state.link
    val zh = LocalConfiguration.current.locales[0].language == "zh"
    val ids = layout.mainIds
    val focus = scene.focusedWindow?.windowId
    val pair = ids.mapNotNull { id -> scene.visibleWindows.singleOrNull { it.windowId == id }?.let(StageFrameIdentity::active) }
    val sameUser = samePaneUser(scene.visibleWindows.filter { it.windowId in ids }.map { it.userId })
    val valid = layout.split != null && pair.size == 2 && focus in ids && !state.interacting &&
        !state.busy && !ui.memory.busy && !state.launchInProgress && !scene.visibleWindows.any { it.isFullscreen }
    if (current != null && (!valid || !sameUser || !current.matches(scene, ids))) {
        SideEffect { state.unlink() }
        return
    }
    if (!valid || focus == null || !state.splitToolsOpen && current == null) return
    val editor by OpalDeskImeChannel.editorStateFlow.collectAsState()
    val localEditing by OpalImeFocusTracker.localComposeTextFieldFocusedFlow.collectAsState()
    val paused = state.hostIme || editor.inputActive || localEditing
    if (paused) SideEffect { current?.pauseTaps() }
    val policy = current?.policy ?: LinkPolicy()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val profile by io.github.lengsukq.opaldesk.prefs.ProfileConfigStore.stateFlow.collectAsState()
    val launcher = rememberMultitaskLauncher(ui)
    val windows = scene.windows.associateBy { it.windowId }
    val splitInput = MultitaskSplitInput(ui, layout, ctx, profile.activeSlotId, profile.loadRevision,
        profile.workingConfig.multitaskLayouts, LocalDesktopRenderGrant.current, MultitaskSplitMembers.capture(layout, windows))
    fun apply(next: LinkPolicy) {
        state.unlink()
        val grant = DesktopSessionCoordinator.commandGrant() ?: return
        if (sameUser && (next.scroll || next.tap)) state.link = PaneLink(grant, pair, focus, next) {
            state.hostIme || OpalDeskImeChannel.editorStateFlow.value.inputActive || OpalImeFocusTracker.localComposeTextFieldFocused
        }
        state.splitToolsOpen = false
    }
    val top = with(androidx.compose.ui.platform.LocalDensity.current) { layout.toolbar.top.toDp() }
    Row(Modifier.align(Alignment.TopCenter).offset(y = (top - 44.dp).coerceAtLeast(0.dp))
        .desktopMenuGlass(OpalShapes.capsule, 5.dp, true).horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically) {
        @Composable fun action(text: String, active: Boolean, click: () -> Unit) {
            OpalText(text, Modifier.desktopMotionClick(onClick = click).padding(12.dp), fontSize = 12.sp,
                color = if (active) OpalPalette.AccentBlue else OpalPalette.TextPrimary)
        }
        if (state.splitToolsOpen) {
            if (!sameUser) OpalText(if (zh) "跨用户不可同步" else "Cannot link different profiles", fontSize = 12.sp)
            if (sameUser) action(if (zh) "同步滚动" else "Link scroll", policy.scroll) { apply(policy.copy(scroll = !policy.scroll)) }
            if (sameUser) action(if (zh) "同步点击" else "Link taps", policy.tap) { apply(policy.copy(tap = !policy.tap)) }
            action(if (zh) "均分" else "Equal", false) { if (splitInput.commit(500)) state.splitToolsOpen = false }
            action(if (zh) "交换" else "Swap", false) {
                if (launcher.exchangeStacked(layout, windows.getValue(ids[0]), windows.getValue(ids[1]))) state.splitToolsOpen = false
            }
            if (layout.order.size == 2) action(if (zh) "放大" else "Enlarge", false) {
                state.splitToolsOpen = false
                state.unlink()
                state.browsing = PaneBrowse(MultitaskSlotScope(state.modeGeneration, profile, scene),
                    ids.map { MultitaskCellIdentity(windows.getValue(it)) }, true, focus)
            }
        }
        if (current != null) {
            if (paused && policy.tap) OpalText(if (zh) "输入中 · 已暂停同步点击" else "Typing · taps paused",
                color = OpalPalette.TextSecondary, fontSize = 12.sp)
            val name = when {
                policy.scroll && policy.tap -> if (zh) "滚动和点击" else "Scroll + taps"
                policy.tap -> if (zh) "点击" else "Taps"
                else -> if (zh) "滚动" else "Scroll"
            }
            action(if (zh) "停止同步$name ×" else "Unlink $name ×", true) { state.unlink() }
        }
    }
}
