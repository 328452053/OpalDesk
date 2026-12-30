package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.prefs.ProfileStoreState
import io.github.lengsukq.opaldesk.protocol.CompositorScene
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.protocol.WindowRect

/** Only indexes are permuted. Empty slots never become fake task IDs, native displays or saved windows. */
internal data class MixedCellOrder(val preset: MultitaskPreset, val indexes: List<Int>) {
    fun place(next: Int, cell: Int): MixedCellOrder? {
        val at = indexes.indexOf(cell)
        if (next !in indexes.indices || at < next) return null
        return copy(indexes = indexes.toMutableList().apply { this[at] = this[next]; this[next] = cell })
    }

    companion object {
        fun natural(preset: MultitaskPreset) = MixedCellOrder(preset, (0 until preset.portraitColumns + 2).toList())
    }
}

internal data class MultitaskSlotScope(val generation: Long, val slot: Int, val revision: Long,
    val renderer: Long, val width: Int, val height: Int, val dpi: Int) {
    constructor(generation: Long, profile: ProfileStoreState, scene: CompositorScene) : this(generation,
        profile.activeSlotId, profile.loadRevision, scene.chromeRendererGeneration, scene.canvasWidth, scene.canvasHeight, scene.canvasDpi)
}

internal data class ScopedCellOrder(val scope: MultitaskSlotScope, val order: MixedCellOrder)

/** A one-use request belongs to one rendered vacancy, not just a row number in a later layout. */
internal class MultitaskVacancy private constructor(
    val scope: MultitaskSlotScope, val layout: MultitaskLayout, val cell: WindowRect,
    private val occupants: List<MultitaskCellIdentity>,
) {
    fun permits(current: MultitaskSlotScope, now: MultitaskLayout?, scene: CompositorScene): Boolean =
        current == scope && now == layout && !scene.resourceProtected &&
            scene.activeVdCount < minOf(scene.maxVdCount, scene.softVdBudget) && sameOccupants(scene)

    fun acceptsLaunch(current: MultitaskSlotScope, now: MultitaskLayout?, scene: CompositorScene, id: Int): Boolean =
        current == scope && now != null && now.preset == layout.preset && now.page == layout.page &&
            now.toolbar == layout.toolbar && now.canvasBottom == layout.canvasBottom && now.splitPermille == layout.splitPermille &&
            now.mainCells == layout.mainCells && isUnchangedOrder(now.order, id) &&
            layout.slots.all { (key, frame) -> now.slots[key] == frame } &&
            scene.visibleWindows.any { it.windowId == id } && !scene.resourceProtected &&
            sameOccupants(scene, except = id) && occupants.none { it.id == id } &&
            scene.activeVdCount <= minOf(scene.maxVdCount, scene.softVdBudget)

    fun canFinish(current: MultitaskSlotScope, now: MultitaskLayout?, stateOrder: List<Int>, statePage: Int,
        scene: CompositorScene, id: Int) = statePage == layout.page && isUnchangedOrder(stateOrder, id) &&
        acceptsLaunch(current, now, scene, id)

    /** A just-published Binder receipt may already be stale when the coroutine resumes on the UI thread. */
    fun acceptsReceipt(current: MultitaskSlotScope, now: MultitaskLayout?, stateOrder: List<Int>, statePage: Int,
        scene: CompositorScene, opened: CompositorWindow): Boolean {
        val live = scene.soleMultitaskFocus() ?: return false
        return opened.focused && opened.isLive && opened.taskVerified && opened.displayUniqueId.isNotBlank() &&
            MultitaskCellIdentity(live) == MultitaskCellIdentity(opened) && live.isLive &&
            canFinish(current, now, stateOrder, statePage, scene, opened.windowId)
    }

    // A render is allowed to have appended the newly opened app already, but no other reorder is ours.
    private fun isUnchangedOrder(order: List<Int>, opened: Int) = order == layout.order || order == layout.order + opened

    private fun sameOccupants(scene: CompositorScene, except: Int? = null): Boolean =
        scene.visibleWindows.count { it.windowId != except } == occupants.size &&
            occupants.all { it.stillIn(scene) } && scene.visibleWindows.none { it.isFullscreen }

    fun canOpen(entry: InstalledAppEntry, scene: CompositorScene): Boolean =
        scene.windows.none { it.pkg == entry.pkg && it.userId == entry.userId }

    fun orderAfter(current: MixedCellOrder?): MixedCellOrder? {
        if (!layout.preset.isMixed) return null
        val base = current?.takeIf { it.preset == layout.preset } ?: MixedCellOrder.natural(layout.preset)
        return base.place(layout.mainIds.size, layout.mainCells.indexOf(cell))
    }

    fun label(zh: Boolean): String {
        if (layout.emptyLower == cell) return if (zh) "添加到下方" else "Add to lower pane"
        val index = layout.mainCells.indexOf(cell)
        val columns = layout.preset.portraitColumns
        if (index < 0) return if (zh) "添加到空格" else "Add to empty pane"
        if (index < columns) return if (zh) "添加到竖向第 ${index + 1} 格" else "Add to portrait pane ${index + 1}"
        val right = !layout.preset.mixedPortraitRight
        val upper = index == columns
        return if (zh) "添加到" + (if (right) "右" else "左") + (if (upper) "上" else "下") + "格"
        else "Add to " + (if (upper) "upper " else "lower ") + (if (right) "right" else "left")
    }

    companion object {
        fun capture(scope: MultitaskSlotScope, layout: MultitaskLayout, cell: WindowRect, scene: CompositorScene): MultitaskVacancy? {
            if (cell !in layout.emptyMains && cell != layout.emptyLower || cell.isEmpty ||
                layout.order.toSet() != scene.visibleWindows.map { it.windowId }.toSet() ||
                scene.visibleWindows.any { !it.isLive || !it.taskVerified || it.displayUniqueId.isBlank() ||
                    !StageLaunchController.confirmed(scene, it.windowId, it.appKey) }) return null
            return MultitaskVacancy(scope, layout, cell, scene.visibleWindows.map(::MultitaskCellIdentity))
                .takeIf { it.permits(scope, layout, scene) }
        }
    }
}
