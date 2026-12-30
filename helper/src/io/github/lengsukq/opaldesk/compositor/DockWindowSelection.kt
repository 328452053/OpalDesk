package io.github.lengsukq.opaldesk.compositor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.DesktopSessionCoordinator
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.prefs.ProfileConfigStore
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.ui.OpalPalette
import io.github.lengsukq.opaldesk.ui.OpalText
import io.github.lengsukq.opaldesk.ui.packStringResource as stringResource

/** A popup cannot inherit a recycled ID, an app clone, or a different render owner. */
internal class DockInstanceSet private constructor(val windows: List<CompositorWindow>) {
    fun current(opened: CompositorWindow, live: List<CompositorWindow>): CompositorWindow? {
        if (opened !in windows || !opened.taskVerified || opened.displayUniqueId.isBlank() ||
            opened.displayId <= 0 || opened.taskId <= 0 || opened.isHibernated) return null
        return live.singleOrNull { it.taskVerified && !it.isHibernated && it.windowId == opened.windowId &&
            it.taskId == opened.taskId && it.displayId == opened.displayId && it.displayUniqueId == opened.displayUniqueId &&
            it.appKey == opened.appKey && it.geometryInstanceSlot == opened.geometryInstanceSlot }
    }

    companion object {
        fun capture(windows: List<CompositorWindow>, appKey: String) = DockInstanceSet(windows.filter { it.appKey == appKey }
            .sortedWith(compareBy<CompositorWindow> { it.geometryInstanceSlot }.thenBy { it.windowId }))
    }
}

@Composable
internal fun rememberDockSessionGuard(ui: WorkspaceUiState, opening: Any): () -> Boolean {
    val grant = LocalDesktopRenderGrant.current
    return remember(ui, opening) {
        val profile = ProfileConfigStore.stateFlow.value
        val revision = ui.workspaceModeRevision
        val group = ui.stage.groups?.activeId.takeIf { ui.stageRequested }
        val validate: () -> Boolean = {
            val active = ProfileConfigStore.stateFlow.value
            ui.contextMenuTarget === opening && grant != null && DesktopSessionCoordinator.isCurrent(grant) &&
                active.activeSlotId == profile.activeSlotId && active.loadRevision == profile.loadRevision &&
                revision == ui.workspaceModeRevision && group == ui.stage.groups?.activeId.takeIf { ui.stageRequested } &&
                !ui.stage.busy && !ui.memory.switching && !ui.memory.exiting && BridgeClient.statusFlow.value.connected
        }
        validate
    }
}

@Composable
internal fun DockInstanceRows(instances: DockInstanceSet, live: List<CompositorWindow>,
    selectable: (CompositorWindow) -> Boolean, choose: (CompositorWindow) -> Unit) {
    if (instances.windows.size < 2) return
    OpalText(stringResource(R.string.dock_instances, instances.windows.size), fontSize = 11.sp, color = OpalPalette.TextSecondary)
    instances.windows.forEachIndexed { index, opened ->
        val current = instances.current(opened, live)?.takeIf(selectable)
        val number = stringResource(R.string.canvas_window_number, index + 1)
        val name = if (opened.userId == 0 && opened.title.isNotBlank()) "$number · ${opened.title.take(32)}" else number
        val status = when {
            opened.isHibernated -> R.string.dock_instance_asleep
            current == null -> R.string.desktop_entry_unavailable
            current.stageParked -> R.string.dock_instance_parked
            current.isMinimized -> R.string.dock_instance_minimized
            current.focused -> R.string.dock_instance_focused
            else -> R.string.dock_instance_open
        }
        ContextMenuRow(stringResource(R.string.dock_instance_row, name, stringResource(status)), enabled = current != null) { choose(opened) }
    }
}

/** Actual measured height, not a count × row estimate, anchors menus above the short-screen Dock. */
@Composable
internal fun DockContextMenuLayout(anchor: Offset, width: Int, height: Int, topBar: Float,
    modifier: Modifier, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val viewport = WindowMenuViewport(width.coerceAtLeast(1), height.coerceAtLeast(1), density.density, topBar, density.fontScale)
    Layout(modifier = modifier, content = content) { items, constraints ->
        val menu = items.single().measure(Constraints(maxWidth = minOf(viewport.menuWidth, constraints.maxWidth),
            maxHeight = minOf(viewport.heightLimit, constraints.maxHeight)))
        val pos = viewport.position(anchor, menu.height)
        layout(constraints.maxWidth, constraints.maxHeight) { menu.place(pos.x, pos.y) }
    }
}
