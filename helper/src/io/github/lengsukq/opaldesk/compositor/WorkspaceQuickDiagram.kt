package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.prefs.MultitaskGrid
import io.github.lengsukq.opaldesk.prefs.SavedLayoutWindow
import io.github.lengsukq.opaldesk.prefs.WorkspaceLaunchMode
import io.github.lengsukq.opaldesk.prefs.WorkspaceSnapshot
import io.github.lengsukq.opaldesk.protocol.CompositorScene
import io.github.lengsukq.opaldesk.protocol.WindowRect
import kotlin.math.roundToInt

private const val MAX_DIAGRAM_TILES = 10

internal fun workspaceQuickLayoutDiagram(snapshot: WorkspaceSnapshot, owner: WorkspaceBinding, density: Float,
    topInsetDp: Float): List<List<Float>> {
    if (snapshot.mode == WorkspaceLaunchMode.MULTITASK) {
        val preset = MultitaskPreset.entries.firstOrNull { it.name == snapshot.preset } ?: MultitaskPreset.AUTO
        val layout = MultitaskLayoutPolicy.plan(owner.width, owner.height, density, topInsetDp,
            (1..snapshot.members.size).toList(), snapshot.page, preset, custom = MultitaskGrid.fromKey(snapshot.preset),
            splitPermille = snapshot.splitPermille)
        return layout?.slots?.values.orEmpty().map { it.normalized(owner) }.checked()
    }
    val members = snapshot.stage?.let { it.groups.firstOrNull { group -> group.id == it.activeGroupId }?.windows ?: it.groups.firstOrNull()?.windows } ?: snapshot.windows
    return members.map { it.normalized() }.checked()
}

internal fun workspaceQuickGroupDiagram(group: StageTaskGroup, scene: CompositorScene, owner: WorkspaceBinding) =
    (scene.windows.filter { it.windowId in group.windows }.map { it.frame.normalized(owner) } +
        group.deferred.map { it.normalized() }).checked()

private fun SavedLayoutWindow.normalized() = listOf(leftRatio, topRatio, rightRatio, bottomRatio)

private fun WindowRect.normalized(owner: WorkspaceBinding) = listOf(
    left / owner.width.toFloat(), top / owner.height.toFloat(),
    right / owner.width.toFloat(), bottom / owner.height.toFloat(),
)

/** This field carries coarse geometry only; no window IDs, pixels or app metadata. */
private fun List<List<Float>>.checked() = asSequence().filter { rect -> rect.all(Float::isFinite) }
    .map { rect -> rect.map { (it.coerceIn(0f, 1f) * 100).roundToInt() / 100f } }
    .filter { it[2] > it[0] && it[3] > it[1] }.distinct().take(MAX_DIAGRAM_TILES).toList()

internal data class WorkspaceQuickRecent(val groups: List<Int> = emptyList(), val layouts: List<String> = emptyList()) {
    fun record(selection: WorkspaceQuickSelection): WorkspaceQuickRecent = when (selection) {
        is WorkspaceQuickSelection.Group -> copy(groups = groups.promote(selection.group.id))
        is WorkspaceQuickSelection.Layout -> copy(layouts = layouts.promote(selection.template.id))
        else -> this
    }

    private fun <T> List<T>.promote(id: T) = (listOf(id) + filterNot { it == id }).take(4)
}

internal fun <T> List<T>.rank(id: T) = indexOf(id).takeIf { it >= 0 } ?: Int.MAX_VALUE
