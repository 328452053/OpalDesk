package io.github.lengsukq.opaldesk.compositor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.DesktopRenderGrant
import io.github.lengsukq.opaldesk.DesktopSessionCoordinator
import io.github.lengsukq.opaldesk.sendWindowActionAsyncImpl
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.prefs.ProfileConfigStore
import io.github.lengsukq.opaldesk.prefs.ProfileStoreState
import io.github.lengsukq.opaldesk.protocol.CompositorScene
import io.github.lengsukq.opaldesk.protocol.CompositorWindow

/** Presentation may fall back to z-order when focus disappears. A command must never do so. */
internal fun CompositorScene.focusedTopBarCommandWindow(): CompositorWindow? =
    visibleWindows.singleOrNull { it.focused }?.takeIf { it.isLive && !it.isFullscreen }

internal enum class WorkspaceWindowMenuSurface { FULLSCREEN, CANVAS, TOP_BAR }

/** A slot reload or renderer/mode replacement must invalidate an outstanding popup even
 * when the daemon still reports the same Int window ID. Capture when rendering, not on UP. */
internal data class WorkspaceWindowMenuContext(
    val rendererGeneration: Long?,
    val slot: Int,
    val profileRevision: Long,
    val modeRevision: Long,
    val mode: WorkspaceMode,
    val stageGroupId: Int?,
)

internal class WorkspaceWindowMenuOwner(
    private val context: WorkspaceWindowMenuContext,
    private val window: CompositorWindow,
    private val surface: WorkspaceWindowMenuSurface,
) {
    fun matches(current: WorkspaceWindowMenuContext, scene: CompositorScene): Boolean {
        if (context.rendererGeneration == null || context != current) return false
        // The fullscreen pill belongs to the same first fullscreen window as the renderer.
        val fullscreen = scene.visibleWindows.firstOrNull { it.isFullscreen }
        return when (surface) {
            WorkspaceWindowMenuSurface.TOP_BAR -> fullscreen == null && window.focused && window.isLive &&
                !window.isMinimized && !window.isFullscreen &&
                scene.focusedTopBarCommandWindow()?.let { sameWindowHeaderOwner(window, it) } == true
            WorkspaceWindowMenuSurface.FULLSCREEN ->
                window.isFullscreen && fullscreen != null && sameWindowMenuIdentity(window, fullscreen)
            WorkspaceWindowMenuSurface.CANVAS ->
                current.mode == WorkspaceMode.CANVAS && fullscreen == null && !window.isFullscreen &&
                    scene.visibleWindows.any { sameWindowHeaderOwner(window, it) }
        }
    }
}

private fun menuContext(
    ui: WorkspaceUiState, profile: ProfileStoreState, grant: DesktopRenderGrant?,
) = WorkspaceWindowMenuContext(
    grant?.generation, profile.activeSlotId, profile.loadRevision, ui.workspaceModeRevision,
    ui.workMode, if (ui.stageRequested) ui.stage.groups?.activeId else null,
)

internal class WorkspaceWindowMenuScope(
    private val ui: WorkspaceUiState,
    private val grant: DesktopRenderGrant?,
    private val context: WorkspaceWindowMenuContext,
) {
    private fun valid(owner: WorkspaceWindowMenuOwner, scene: CompositorScene): Boolean =
        grant != null && DesktopSessionCoordinator.isCurrent(grant) && BridgeClient.statusFlow.value.connected &&
            !ui.memory.switching && !ui.memory.exiting &&
            owner.matches(menuContext(ui, ProfileConfigStore.stateFlow.value, grant), scene)

    fun guard(window: CompositorWindow, surface: WorkspaceWindowMenuSurface): () -> Boolean {
        val owner = WorkspaceWindowMenuOwner(context, window, surface)
        return { valid(owner, BridgeClient.sceneFlow.value) }
    }

    private fun focusedTarget(window: CompositorWindow): (CompositorScene) -> Boolean {
        val owner = WorkspaceWindowMenuOwner(context, window, WorkspaceWindowMenuSurface.TOP_BAR)
        return { scene -> !(ui.dexSettingsFocused && ui.canPresentSettings()) && valid(owner, scene) }
    }

    fun onFocusedCommand(window: CompositorWindow?, action: () -> Unit) {
        if (window != null && focusedTarget(window)(BridgeClient.sceneFlow.value)) action()
    }

    fun toggleFocusedFullscreen(window: CompositorWindow?, onAccepted: () -> Unit) {
        if (window == null || grant == null) return
        val current = focusedTarget(window)
        if (!current(BridgeClient.sceneFlow.value)) return
        onAccepted()
        BridgeClient.sendWindowActionAsyncImpl(window.windowId, BridgeProtocol.WinAction.TOGGLE_FULLSCREEN,
            grant = grant, stillTargets = current)
    }
}

@Composable
internal fun rememberWorkspaceWindowMenuScope(ui: WorkspaceUiState): WorkspaceWindowMenuScope {
    val profile by ProfileConfigStore.stateFlow.collectAsState()
    val grant = LocalDesktopRenderGrant.current
    val context = menuContext(ui, profile, grant)
    return remember(ui, grant, context) { WorkspaceWindowMenuScope(ui, grant, context) }
}
