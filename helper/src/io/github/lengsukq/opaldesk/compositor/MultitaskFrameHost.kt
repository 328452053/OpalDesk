package io.github.lengsukq.opaldesk.compositor

import android.widget.Toast
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.DesktopRenderGrant
import io.github.lengsukq.opaldesk.DesktopSessionCoordinator
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.protocol.CompositorScene
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.protocol.WindowRect
import io.github.lengsukq.opaldesk.updateWindowFrameSync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The pointer is read by the proxy's draw layer only. Cards observe target changes, not every MOVE. */
@Stable
internal class MultitaskDrag(val layout: MultitaskLayout, val source: Int, start: Offset) {
    var point by mutableStateOf(start)
        private set
    var target by mutableStateOf(layout.dropTarget(source, start))
        private set
    var committed = false
        private set

    fun move(next: Offset) {
        if (!next.x.isFinite() || !next.y.isFinite()) {
            target = null
            return
        }
        point = next
        target = layout.dropTarget(source, next)
    }

    fun release(): MultitaskDrop? {
        if (target == null || committed) return null
        return layout.drop(source, point)?.also { committed = true }
    }

    fun badgeOrigin(width: Float, height: Float, lift: Float, returnProgress: Float): Offset {
        val src = layout.slots[source] ?: return Offset.Zero
        val p = returnProgress.coerceIn(0f, 1f)
        val end = Offset(src.left + src.width * .5f, src.top + src.height * .5f)
        val x = point.x.coerceIn(width / 2f, maxOf(width / 2f, layout.toolbar.right - width / 2f))
        val y = (point.y - lift).coerceIn(height / 2f, maxOf(height / 2f, layout.main.bottom - height / 2f))
        val offset = Offset(x, y) * (1f - p) + end * p - Offset(width / 2f, height / 2f)
        return Offset(offset.x.coerceIn(0f, maxOf(0f, layout.toolbar.right - width)),
            offset.y.coerceIn(0f, maxOf(0f, layout.main.bottom - height)))
    }
}

internal data class MultitaskFit(val id: Int, val appKey: String, val area: WindowRect, val generation: Long) {
    fun matches(window: CompositorWindow) = id == window.windowId && appKey == window.appKey
    fun ownedBy(window: CompositorWindow, currentGeneration: Long?) = generation == currentGeneration && matches(window)
}

internal data class MultitaskOriginal(val fit: MultitaskFit, val frame: WindowRect, val presentation: String)

@Stable
internal class MultitaskState {
    var order by mutableStateOf(emptyList<Int>())
    var page by mutableIntStateOf(0)
    var drag by mutableStateOf<MultitaskDrag?>(null)
    var original by mutableStateOf<MultitaskOriginal?>(null)
    var busy by mutableStateOf(false)
    val ownsFrame: Boolean get() = original != null || busy

    /** A transient working area must never become a saved DeX window, including an explicit slot save. */
    fun desktopScene(scene: CompositorScene): CompositorScene {
        val saved = original ?: return scene
        return scene.copy(windows = scene.windows.map {
            if (!saved.fit.matches(it)) it else it.copy(frame = saved.frame, presentation = saved.presentation)
        })
    }
}

@Composable
internal fun rememberMultitaskLayout(
    ui: WorkspaceUiState, scene: CompositorScene, connected: Boolean, fullscreen: Boolean,
    canvasW: Int, canvasH: Int, density: Float, topInsetDp: Float,
): MultitaskLayout? {
    val state = ui.multitask
    val marked = scene.windows.firstOrNull { it.multitaskFrame == true }
    if (!ui.multitaskRequested && !state.ownsFrame && marked == null) return null
    val grant = LocalDesktopRenderGrant.current
    val orphan = marked?.takeUnless {
        state.original?.fit?.ownedBy(it, grant?.generation) == true
    }
    // During a direct Stage → Multitask switch let Stage finish unparking its own windows first.
    val ready = ui.multitaskRequested && connected && !fullscreen && !ui.stage.busy &&
        ui.stage.groups == null && ui.stage.managedWindows.isEmpty() && scene.windows.none { it.stageParked }
    val order = if (ready) remember(scene.windows, state.order) {
        MultitaskLayoutPolicy.reconcile(state.order, scene)
    } else emptyList()
    val layout = if (ready) remember(canvasW, canvasH, density, topInsetDp, order, state.page) {
        MultitaskLayoutPolicy.plan(canvasW, canvasH, density, topInsetDp, order, state.page)
    } else null
    SideEffect {
        if (layout != null) {
            state.order = layout.order
            state.page = layout.page
        }
        if (state.drag?.layout != layout) state.drag = null
    }
    key(grant) { MultitaskFrameEffect(ui, scene, connected, layout, grant, orphan) }
    return layout
}

/**
 * Only the main app ever needs a transient resize. The other cards use their already mounted
 * textures, preserving app resolution and the normal memory-pressure/hibernation policy.
 * No commands on pointer motion. Changing focus rapidly coalesces before doing any Binder work.
 */
@Composable
private fun MultitaskFrameEffect(
    ui: WorkspaceUiState, scene: CompositorScene, connected: Boolean, layout: MultitaskLayout?,
    grant: DesktopRenderGrant?, orphan: CompositorWindow?,
) {
    val ctx = LocalContext.current
    val state = ui.multitask
    val scope = rememberDesktopCommandScope()
    val active = ui.multitaskRequested
    val focused = scene.focusedWindow
    val target = if (grant != null && layout != null && focused != null && focused.multitaskFrame != null &&
        focused.isLive && !focused.renderResolutionPinned &&
        !focused.isFullscreen && layout.main.width >= 260 && layout.main.height >= 260)
        MultitaskFit(focused.windowId, focused.appKey, layout.main, grant.generation) else null
    var failed by remember { mutableStateOf<MultitaskFit?>(null) }
    val old = state.original
    val oldExists = old != null && old.fit.generation == grant?.generation && scene.windows.any(old.fit::matches)
    LaunchedEffect(active, connected, layout != null, target, state.busy, oldExists, orphan?.windowId) {
        if (state.busy) return@LaunchedEffect
        if (!connected || grant == null || !DesktopSessionCoordinator.isCurrent(grant)) {
            state.original = null
            state.order = emptyList()
            state.page = 0
            if (active) ui.multitaskRequested = false
            return@LaunchedEffect
        }
        if (!oldExists) state.original = null
        // Recover only positively identified multitask frames after renderer loss, never a Stage frame.
        // A missing flag in an older scene is NOT permission to issue a restore.
        if (orphan != null) {
            var backoff = 200L
            while (DesktopSessionCoordinator.isCurrent(grant)) {
                val live = BridgeClient.sceneFlow.value.windows.firstOrNull { it.windowId == orphan.windowId }
                if (live?.multitaskFrame != true || live.appKey != orphan.appKey) break
                val ok = withContext(Dispatchers.IO) {
                    val released = updateMultitaskFrame(grant, orphan.windowId, null)
                    if (released) BridgeClient.refreshSceneSnapshot()
                    released
                }
                if (ok) break
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(5_000L)
            }
            return@LaunchedEffect
        }
        if (active && layout == null) return@LaunchedEffect // true fullscreen temporarily owns the canvas
        val previous = state.original
        if (previous?.fit == target || (target != null && target == failed)) return@LaunchedEffect
        failed = null
        if (target != null) delay(80L)
        val incoming = target?.let { fit ->
            BridgeClient.sceneFlow.value.focusedWindow?.takeIf { fit.matches(it) && it.isLive && !it.isFullscreen }
                ?: return@LaunchedEffect
        }
        state.busy = true
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            try {
                val same = previous != null && incoming != null && previous.fit.matches(incoming)
                val restore = previous?.takeUnless { same || BridgeClient.sceneFlow.value.windows.none(it.fit::matches) }
                val restored = restore == null || withContext(Dispatchers.IO) {
                    updateMultitaskFrame(grant, restore.fit.id, null)
                }
                if (!same) state.original = null
                if (!restored && restore != null) {
                    // The daemon-side marker survives a failed ACK and a complete UI recreation.
                    Toast.makeText(ctx, R.string.multitask_restore_pending, Toast.LENGTH_SHORT).show()
                }
                if (target != null && incoming != null && ui.multitaskRequested && restored &&
                    BridgeClient.sceneFlow.value.focusedWindow?.let { target.matches(it) && !it.isFullscreen } == true) {
                    val saved = if (same) previous!!.copy(fit = target)
                        else MultitaskOriginal(target, incoming.frame, incoming.presentation)
                    state.original = saved
                    val fitted = withContext(Dispatchers.IO) { updateMultitaskFrame(grant, target.id, target.area) }
                    if (!fitted) {
                        state.original = previous.takeIf { same }
                        failed = target // Keep aspect-fit content; do not spin on an unresponsive task.
                    }
                }
                withContext(Dispatchers.IO) { BridgeClient.refreshSceneSnapshot() }
            } finally {
                state.busy = false
            }
        }
    }
}

private fun updateMultitaskFrame(grant: DesktopRenderGrant, id: Int, frame: WindowRect?): Boolean {
    val presentation = if (frame == null) BridgeProtocol.Presentation.MULTITASK_RESTORE
        else BridgeProtocol.Presentation.MULTITASK_AREA
    val r = frame ?: WindowRect(0, 0, 0, 0)
    repeat(2) {
        if (!DesktopSessionCoordinator.isCurrent(grant)) return false
        if (BridgeClient.updateWindowFrameSync(id, r.left, r.top, r.right, r.bottom, presentation, grant)) return true
    }
    return false
}
