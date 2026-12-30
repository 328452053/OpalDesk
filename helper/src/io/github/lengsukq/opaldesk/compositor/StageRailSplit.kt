package io.github.lengsukq.opaldesk.compositor

import androidx.compose.ui.geometry.Offset
import io.github.lengsukq.opaldesk.protocol.CompositorScene
import io.github.lengsukq.opaldesk.protocol.WindowRect

internal enum class StageSplitEdge { LEFT, RIGHT, TOP, BOTTOM }

/** Hover and commit share the exact same frames. A group is not consent to split its members. */
internal data class StageRailSplitTarget(
    val sourceId: Int, val anchorId: Int, val area: WindowRect, val anchor: WindowRect,
    val edge: StageSplitEdge, val incoming: WindowRect, val remaining: WindowRect,
) {
    fun frames(groups: StageTaskGroups, scene: CompositorScene): Map<Int, WindowRect>? {
        val source = groups.groups.singleOrNull { it.windows == setOf(sourceId) && it.id != groups.activeId } ?: return null
        if (source.deferred.isNotEmpty() || sourceId !in groups.hiddenByStage || anchorId !in groups.active.windows)
            return null
        if (scene.windows.none { it.windowId == sourceId && it.stageParked && it.isLive }) return null
        val active = scene.visibleWindows.filter { it.windowId in groups.active.windows }
        if (active.any { !StageLaunchPolicy.owns(it) || it.isFullscreen } ||
            active.none { it.windowId == anchorId && it.frame == anchor }) return null
        return active.associate { it.windowId to it.frame } + mapOf(anchorId to remaining, sourceId to incoming)
    }
}

internal object StageRailSplit {
    private const val ENTER_ZONE = .26f
    private const val EXIT_ZONE = .33f
    private const val SWITCH_ADVANTAGE = .06f

    internal fun direction(x: Float, y: Float, old: StageSplitEdge?): StageSplitEdge? {
        if (!x.isFinite() || !y.isFinite() || x !in 0f..1f || y !in 0f..1f) return null
        fun distance(edge: StageSplitEdge) = when (edge) {
            StageSplitEdge.LEFT -> x; StageSplitEdge.RIGHT -> 1f - x
            StageSplitEdge.TOP -> y; StageSplitEdge.BOTTOM -> 1f - y
        }
        val nearest = StageSplitEdge.entries.minBy(::distance)
        if (old != null && distance(old) <= EXIT_ZONE && distance(old) - distance(nearest) < SWITCH_ADVANTAGE) return old
        return nearest.takeIf { distance(it) <= ENTER_ZONE }
    }

    fun resolve(sourceId: Int, groups: StageTaskGroups, scene: CompositorScene, area: WindowRect,
        local: Offset, gap: Int, previous: StageRailSplitTarget?): StageRailSplitTarget? {
        val source = groups.groups.firstOrNull { it.id == sourceId } ?: return null
        val incoming = source.windows.singleOrNull() ?: return null
        if (source.deferred.isNotEmpty() || incoming !in groups.hiddenByStage) return null
        val target = scene.visibleWindows.asSequence().filter { it.windowId in groups.active.windows }
            .filter { w -> local.x >= w.frame.left && local.x < w.frame.right &&
                local.y >= w.frame.top && local.y < w.frame.bottom }.maxByOrNull { it.zOrder } ?: return null
        val frame = target.frame
        if (frame.left < area.left || frame.top < area.top || frame.right > area.right ||
            frame.bottom > area.bottom || frame.isEmpty) return null
        val prior = previous?.takeIf { it.anchorId == target.windowId && it.anchor == frame && it.area == area }?.edge
        val edge = direction((local.x - frame.left) / frame.width, (local.y - frame.top) / frame.height, prior) ?: return null
        val pair = halves(frame, gap, edge) ?: return null
        return StageRailSplitTarget(incoming, target.windowId, area, frame, edge, pair.first, pair.second)
            .takeIf { it.frames(groups, scene) != null }
    }

    internal fun halves(frame: WindowRect, gap: Int, edge: StageSplitEdge): Pair<WindowRect, WindowRect>? {
        val vertical = edge == StageSplitEdge.TOP || edge == StageSplitEdge.BOTTOM
        fun transpose(r: WindowRect) = WindowRect(r.top, r.left, r.bottom, r.right)
        val axis = if (vertical) transpose(frame) else frame
        val (low, high) = StageWorkspaceLayout.splitPair(axis, axis.left + axis.width / 2, gap) ?: return null
        val first = if (vertical) transpose(low) else low
        val second = if (vertical) transpose(high) else high
        return if (edge == StageSplitEdge.TOP || edge == StageSplitEdge.LEFT) first to second else second to first
    }
}

internal fun StageSplitEdge.dropHint(zh: Boolean): String = when (this) {
    StageSplitEdge.LEFT -> if (zh) "松手放到左侧" else "Drop on left"
    StageSplitEdge.RIGHT -> if (zh) "松手放到右侧" else "Drop on right"
    StageSplitEdge.TOP -> if (zh) "松手放到上方" else "Drop above"
    StageSplitEdge.BOTTOM -> if (zh) "松手放到下方" else "Drop below"
}
