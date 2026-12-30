package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import kotlin.math.abs
import io.github.lengsukq.opaldesk.input.WindowPresetSizing

/** Unlike a portable geometry key, this identity is invalid after a window/task/display is replaced. */
internal data class CanvasResizeOwner(val key: String, val window: Int, val task: Int, val display: Int, val unique: String) {
    companion object {
        fun of(w: CompositorWindow): CanvasResizeOwner? =
            if (w.isLive && !w.isMinimized && w.taskVerified && w.taskId > 0 && w.displayId > 0 && w.displayUniqueId.isNotBlank())
                CanvasResizeOwner(WorkspaceSnapshotPolicy.key(w), w.windowId, w.taskId, w.displayId, w.displayUniqueId)
            else null
    }
}

internal class CanvasResizeJournal {
    private var owners = emptyMap<String, CanvasResizeOwner>()
    private val previous = mutableMapOf<String, Pair<CanvasResizeOwner, CanvasTile>>()
    fun sync(windows: List<CompositorWindow>) {
        val next = windows.mapNotNull(CanvasResizeOwner::of).associateBy { it.key }
        if (next == owners) return
        previous.entries.removeAll { (key, record) -> next[key] != record.first }
        owners = next
    }
    fun owner(key: String) = owners[key]
    fun record(base: CanvasTile, capture: CanvasResizeOwner?) {
        if (capture != null && capture == owners[base.key]) previous[base.key] = capture to base
    }
    fun available(window: CompositorWindow): Boolean {
        val owner = CanvasResizeOwner.of(window) ?: return false
        return previous[owner.key]?.first == owner
    }
    fun take(window: CompositorWindow): CanvasTile? {
        if (!available(window)) return null
        return previous.remove(WorkspaceSnapshotPolicy.key(window))?.second
    }
    fun forget(key: String) { previous.remove(key) }
    fun clear() { previous.clear() }
}

internal fun CanvasTile.currentSizeShortcut(): WindowSizeShortcut? {
    if (!valid) return null
    val ratio = width / height
    return WindowSizeShortcut.entries.firstOrNull {
        val desired = WindowPresetSizing.contentAspect(it.preset)
        abs(ratio / desired - 1f) <= .002f
    }
}
