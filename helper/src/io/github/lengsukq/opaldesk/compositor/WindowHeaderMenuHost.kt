package io.github.lengsukq.opaldesk.compositor

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateBounds
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.zIndex
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.ui.DesktopMotionStyle
import io.github.lengsukq.opaldesk.ui.LocalDesktopChromeAppearance

/** A menu in a replaced workspace must never survive on the next display, even as an image. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun WindowHeaderMenuHost(ui: WorkspaceUiState, canvasWidth: Int, canvasHeight: Int, topBarDp: Float) {
    if (canvasWidth <= 0 || canvasHeight <= 0) return
    key(ui, ui.workMode, LocalDesktopRenderGrant.current, ui.memory.binding?.slot) {
        val request = ui.windowHeaderMenu
        ReversibleChromePresence(request != null) { fraction ->
            var previous by remember { mutableStateOf(request) }
            var settingsBehind by remember { mutableStateOf(false) }
            val settingsShowing = ui.canPresentSettings()
            SideEffect { if (request != null) { previous = request; settingsBehind = settingsShowing } }
            val anchorOwner = request ?: previous ?: return@ReversibleChromePresence
            val scene by BridgeClient.sceneFlow.collectAsState()
            val status by BridgeClient.statusFlow.collectAsState()
            val ownerValid = anchorOwner.hasVisibleOwner(ui.dexSettingsFocused && ui.canPresentSettings()) { id ->
                status.connected && scene.visibleWindows.any { it.windowId == id }
            }
            if (!ownerValid || ui.memory.exiting || (request == null && ui.hasAnyOpenOverlay(ignoreSettingsWindow = settingsBehind))) {
                LaunchedEffect(request, ownerValid) {
                    if (!ownerValid && request != null && ui.windowHeaderMenu === request) ui.windowHeaderMenu = null
                }
                return@ReversibleChromePresence
            }
            val appearance = LocalDesktopChromeAppearance.current
            if (request != null) Box(Modifier.fillMaxSize().zIndex(10_051f).pointerInput(request) {
                detectTapGestures { if (ui.windowHeaderMenu === request) ui.windowHeaderMenu = null }
            })
            LookaheadScope {
                Layout(
                    modifier = Modifier.fillMaxSize().zIndex(10_052f),
                    content = {
                        val bounds = if (appearance.speed == 0) Modifier else Modifier.animateBounds(this@LookaheadScope,
                            boundsTransform = { _, _ -> DesktopMotionStyle.SNAP.spec(appearance) })
                        PanelExitLayer(request != null, fraction, bounds) {
                            if (request != null) key(request.windowId) {
                                CommandContentTransition(request, Modifier, { _, _ -> 1 }) { current ->
                                    val invocation = remember(current) { WindowMenuInvocation(current) }
                                    WindowHeaderMenu(current) { index -> invocation.activate(index, {
                                        ui.windowHeaderMenu === current && current.hasVisibleOwner(
                                            ui.dexSettingsFocused && ui.canPresentSettings()) { id ->
                                            BridgeClient.statusFlow.value.connected &&
                                                BridgeClient.sceneFlow.value.visibleWindows.any { it.windowId == id }
                                        }
                                    }, { if (ui.windowHeaderMenu === current) ui.windowHeaderMenu = null }) }
                                }
                            }
                        }
                    },
                ) { items, constraints ->
                    val w = minOf(canvasWidth, constraints.maxWidth)
                    val h = minOf(canvasHeight, constraints.maxHeight)
                    if (w <= 0 || h <= 0) layout(constraints.maxWidth, constraints.maxHeight) {} else {
                        val viewport = WindowMenuViewport(w, h, density, topBarDp, fontScale)
                        val panel = items.single().measure(Constraints(minWidth = viewport.menuWidth,
                            maxWidth = viewport.menuWidth, maxHeight = viewport.heightLimit))
                        val anchor = viewport.position(anchorOwner.anchor, panel.height)
                        layout(constraints.maxWidth, constraints.maxHeight) { panel.place(anchor.x, anchor.y) }
                    }
                }
            }
        }
    }
}
