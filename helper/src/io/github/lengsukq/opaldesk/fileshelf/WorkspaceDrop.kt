package io.github.lengsukq.opaldesk.fileshelf

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.DragEvent
import android.view.View
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.compositor.DockMotionAnchors
import io.github.lengsukq.opaldesk.compositor.WorkspaceUiState
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal fun SessionShelf.receive(ctx: Context, event: DragEvent): Boolean {
    val activity = generateSequence(ctx) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()
    val permission = runCatching { activity?.requestDragAndDropPermissions(event) }.getOrNull()
    val accepted = runCatching { add(ctx, event.clipData, permission) }.getOrDefault(false)
    if (!accepted) permission?.release()
    return accepted
}

internal fun shelfRecipient(view: View, windows: List<CompositorWindow>, point: Offset,
    bounds: (CompositorWindow) -> Rect?): CompositorWindow? {
    val dock = windows.filter { DockMotionAnchors.get(view, it.appKey)?.contains(point) == true }
    val candidate = if (dock.isNotEmpty()) dock.singleOrNull() else windows.sortedByDescending { it.zOrder }
        .firstOrNull { !it.isMinimized && bounds(it)?.contains(point) == true }
    return candidate?.takeIf(FileShelfDelivery::isVerifiedTarget)
}

internal class WorkspaceDrop {
    val guard = FileShelfDropGuard()
    var gesture by mutableStateOf<FileShelfDropGuard.Gesture?>(null)
    var hovered by mutableStateOf<CompositorWindow?>(null)
    var shelfBounds: Rect? = null
    var overShelf by mutableStateOf(false)
    var hint by mutableStateOf<CompositorWindow?>(null)
    fun reset() {
        gesture?.let(guard::cancel)
        gesture = null
        hovered = null
        shelfBounds = null
        overShelf = false
    }
}

@Composable
internal fun Modifier.workspaceDrop(ui: WorkspaceUiState): Modifier {
    val ctx = LocalContext.current
    val view = LocalView.current
    val transfer = ui.transfers
    val state = transfer.drop
    val zh = LocalConfiguration.current.locales[0].language == "zh"
    val grant = io.github.lengsukq.opaldesk.compositor.LocalDesktopRenderGrant.current
    val revision = ui.workspaceModeRevision
    val target = remember(ui, grant, revision, view, zh) {
        object : DragAndDropTarget {
            fun allowed() = grant != null && io.github.lengsukq.opaldesk.DesktopSessionCoordinator.isCurrent(grant) &&
                ui.workspaceModeRevision == revision && !ui.hasAnyOpenOverlay() && BridgeClient.statusFlow.value.connected &&
                BridgeClient.sceneFlow.value.visibleWindows.none { it.isFullscreen }
            fun windowAt(point: Offset): CompositorWindow? {
                val windows = BridgeClient.sceneFlow.value.visibleWindows.filter { !it.stageParked }
                return shelfRecipient(view, windows, point) { ui.visualGeometry.bounds(it.windowId) }
            }
            override fun onStarted(event: DragAndDropEvent) {
                if (!allowed()) return
                state.reset()
                state.gesture = state.guard.begin(setOf("native"))
            }
            override fun onMoved(event: DragAndDropEvent) {
                val gesture = state.gesture ?: return
                if (!allowed()) { state.reset(); return }
                val point = event.toAndroidDragEvent().let { Offset(it.x, it.y) }
                state.overShelf = state.shelfBounds?.contains(point) == true
                state.hovered = if (state.overShelf) null else windowAt(point)
                state.guard.hover(gesture, state.hovered)
            }
            override fun onExited(event: DragAndDropEvent) {
                state.gesture?.let { state.guard.hover(it, null) }
                state.hovered = null
                state.overShelf = false
            }
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val gesture = state.gesture ?: return false
                if (!allowed()) return false
                val native = event.toAndroidDragEvent()
                val point = Offset(native.x, native.y)
                val inShelf = state.shelfBounds?.contains(point) == true
                if (state.overShelf != inShelf) return false
                val store = inShelf
                val recipient = state.guard.release(gesture, windowAt(point))
                if (!store && recipient == null) return false
                if (!transfer.receive(ctx, native)) {
                    Toast.makeText(ctx, if (zh) "无法读取拖放内容或暂存已满" else "Unreadable item or shelf full", Toast.LENGTH_SHORT).show()
                    return false
                }
                if (!store && recipient != null) transfer.pending = recipient to listOf(transfer.items.first())
                state.reset()
                ui.toggleFileShelf()
                return true
            }
            override fun onEnded(event: DragAndDropEvent) = state.reset()
        }
    }
    DisposableEffect(target) { onDispose { state.reset(); state.hint = null } }
    return dragAndDropTarget(shouldStartDragAndDrop = {
        val description = it.toAndroidDragEvent().clipDescription
        target.allowed() && description != null && (description.hasMimeType("text/*") ||
            description.hasMimeType("image/*") || description.hasMimeType("application/*"))
    }, target = target)
}

@Composable
internal fun WorkspaceDropFeedback(ui: WorkspaceUiState) {
    val state = ui.transfers.drop
    val gesture = state.gesture
    val hint = state.hint?.takeIf {
        !ui.hasAnyOpenOverlay() && FileShelfDropGuard.sameWindow(it, BridgeClient.sceneFlow.value.focusedWindow)
    }
    if (hint == null && state.hint != null) SideEffect { state.hint = null }
    if (gesture == null && hint == null) return
    val zh = LocalConfiguration.current.locales[0].language == "zh"
    val density = LocalDensity.current
    val origin = ui.visualGeometry.canvasOrigin
    LaunchedEffect(hint) { if (hint != null) { delay(4000); state.hint = null } }
    Box(Modifier.fillMaxSize().zIndex(10_031f)) {
        val hovered = state.hovered
        val bounds = hovered?.let { ui.visualGeometry.bounds(it.windowId) }
        if (gesture != null && hovered != null && bounds != null) {
            Box(Modifier.offset { IntOffset((bounds.left - origin.x).toInt(), (bounds.top - origin.y).toInt()) }
                .size(with(density) { bounds.width.toDp() }, with(density) { bounds.height.toDp() })
                .drawWithContent { drawContent(); state.guard.painted(gesture, hovered) }
                .border(3.dp, OpalPalette.AccentBlue, OpalShapes.card)
                .background(OpalPalette.AccentBlue.copy(alpha = .12f)), contentAlignment = Alignment.Center) {
                OpalText(hovered.title, Modifier.desktopMenuGlass(OpalShapes.card, 4.dp).padding(10.dp))
            }
        }
        val label = if (gesture != null) {
            if (zh) "放到这里暂存" else "Drop to keep"
        } else if (zh) "打开中转站" else "Open shelf"
        Box(Modifier.align(Alignment.TopCenter).padding(top = (ui.windowTopInsetDp + 8).dp)
            .desktopMenuGlass(OpalShapes.capsule, 5.dp, true).onGloballyPositioned { state.shelfBounds = it.boundsInRoot() }
            .desktopMotionClick(gesture == null) { state.hint = null; ui.toggleFileShelf() }.padding(14.dp)) {
            OpalText("$label · ${ui.transfers.items.size}/12", color = if (state.overShelf) OpalPalette.AccentBlue else OpalPalette.TextPrimary)
        }
    }
}

@Composable
internal fun ShelfThumbnail(file: ShelfFile) {
    if (!file.mime.startsWith("image/") || file.uri.scheme != "content") return
    val resolver = LocalContext.current.contentResolver
    val image by produceState<android.graphics.Bitmap?>(null, file.id) {
        val signal = android.os.CancellationSignal()
        try {
            value = withContext(Dispatchers.IO) {
                runCatching { resolver.loadThumbnail(file.uri, android.util.Size(96, 96), signal) }.getOrNull()
            }
        } finally { signal.cancel() }
    }
    image?.let { Image(it.asImageBitmap(), null, Modifier.size(36.dp).padding(end = 4.dp)) }
}

/** Observe only. No clipboard read or synthesized long press when an app owns the gesture. */
@Composable
internal fun Modifier.shelfHoldHint(ui: WorkspaceUiState, focused: CompositorWindow?): Modifier {
    val ctx = LocalContext.current
    if (focused == null || !FileShelfDelivery.isVerifiedTarget(focused) || focused.isFullscreen ||
        ui.hasAnyOpenOverlay() || !ctx.getSharedPreferences("shelf_hold", 0).getBoolean(focused.appKey, false)) return this
    val state = ui.transfers.drop
    return pointerInput(focused.appKey, focused.taskId, focused.displayUniqueId, ui.workMode) {
        awaitPointerEventScope {
            var start: PointerInputChange? = null
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.singleOrNull()
                if (change == null || change.type != PointerType.Touch) { start = null; continue }
                if (!change.previousPressed && change.pressed) {
                    start = change.takeIf { ui.visualGeometry.bounds(focused.windowId)?.contains(change.position) == true }
                }
                val down = start ?: continue
                if (down.id != change.id || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                    start = null
                    continue
                }
                if (!change.pressed) {
                    start = null
                    val raw = event.motionEvent ?: continue
                    if (change.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis &&
                        confirmsFileShelfRelease(event.type, false, change.previousPressed, raw.actionMasked, raw.flags,
                            raw.pointerCount, raw.buttonState, raw.actionButton) &&
                        FileShelfDropGuard.sameWindow(focused, BridgeClient.sceneFlow.value.focusedWindow)) state.hint = focused
                }
            }
        }
    }
}

@Composable
internal fun ShelfHoldSetting(windows: List<CompositorWindow>, zh: Boolean) {
    val window = windows.singleOrNull { it.focused && FileShelfDelivery.isVerifiedTarget(it) } ?: return
    val prefs = LocalContext.current.getSharedPreferences("shelf_hold", 0)
    var enabled by remember(window.appKey) { mutableStateOf(prefs.getBoolean(window.appKey, false)) }
    OpalSwitchRow(if (zh) "保留原生长按 · ${window.title}" else "Native hold · ${window.title}",
        if (zh) "关闭后长按松手会显示中转站入口，不读取剪贴板" else "Turn off to show a shelf shortcut after a hold. Clipboard stays private.",
        !enabled, { protect ->
            enabled = !protect
            prefs.edit().putBoolean(window.appKey, !protect).apply()
        })
}
