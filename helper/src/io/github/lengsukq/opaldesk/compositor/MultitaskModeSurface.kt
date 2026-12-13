package io.github.lengsukq.opaldesk.compositor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.protocol.CompositorScene
import io.github.lengsukq.opaldesk.protocol.WindowRect
import io.github.lengsukq.opaldesk.ui.*

@Composable
private fun Modifier.multitaskSlot(r: WindowRect) = with(LocalDensity.current) {
    offset { IntOffset(r.left, r.top) }.size(r.width.toDp(), r.height.toDp())
}

/** Replaces the Dock only while this mode is selected. Keep shortcuts reachable even with zero apps. */
@Composable
internal fun MultitaskModeSurface(
    ui: WorkspaceUiState, scene: CompositorScene, layout: MultitaskLayout, tray: SystemTrayInfo,
    topBarVisible: Boolean, pinned: List<String>, appLabels: Map<String, String>, modifier: Modifier,
) {
    val ctx = LocalContext.current
    val scope = rememberDesktopCommandScope()
    val width = with(LocalDensity.current) { layout.toolbar.width.toDp() }
    val appearance = LocalDesktopChromeAppearance.current
    val entrance = if (appearance.speed == 0) Modifier else Modifier.desktopPanelEntrance(
        duration = appearance.duration(DesktopMotion.ENTER), travelDp = -6f)
    val byId = remember(scene.windows) { scene.windows.associateBy { it.windowId } }
    val favorites = remember(pinned, ui.allApps, scene.windows) {
        val running = scene.windows.mapTo(mutableSetOf()) { it.appKey }
        val apps = ui.allApps.associateBy { it.appKey }
        pinned.filterNot { it in running }.mapNotNull { apps[it] }
    }
    Box(modifier) {
        Row(
            Modifier.multitaskSlot(layout.toolbar).then(entrance).liquidGlassSurface(OpalShapes.card, elevation = 10.dp)
                .padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            val back = stringResource(R.string.workspace_switch_to_desktop)
            Row(Modifier.height(44.dp).clip(OpalShapes.capsule).background(OpalPalette.ChipFill)
                .semantics { contentDescription = back }
                .clickable { ui.multitaskRequested = false }
                .padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                OpalGlyphIcon(ChromeGlyph.BACK, OpalPalette.AccentBlue, 15.dp)
                OpalText(if (width >= 570.dp) back else "DeX", fontWeight = FontWeight.SemiBold,
                    color = OpalPalette.AccentBlue, fontSize = 12.sp, maxLines = 1)
            }
            MultitaskButton(ChromeGlyph.APPS_GRID, stringResource(R.string.taskbar_hidden_dock_apps)) { ui.toggleAppPicker() }
            OpalTopPillDivider()
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                // Stable launch order here, independent of rail swaps. Minimized windows remain restorable.
                for (window in scene.windows.sortedBy { it.windowId }) key(window.windowId) {
                    val active = layout.primary == window.windowId
                    val name = rememberWindowAppTitle(window, appLabels[window.appKey])
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(13.dp))
                        .background(if (active) OpalPalette.ChipActiveFill else Color.Transparent)
                        .semantics { contentDescription = name; selected = active }
                        .clickable {
                            ui.dismissAllPopovers()
                            ui.dexSettingsFocused = false
                            WorkspaceWindowActions.focus(ui, window)
                        }, contentAlignment = Alignment.Center) {
                        MultitaskIcon(window.pkg, window.userId, window.profileType, 26.dp)
                        if (!window.isMinimized) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 1.dp)
                            .size(if (active) 13.dp else 4.dp, 3.dp).clip(OpalShapes.capsule)
                            .background(if (active) OpalPalette.AccentBlue else OpalPalette.TextSecondary))
                    }
                }
                if (favorites.isNotEmpty() && byId.isNotEmpty()) OpalTopPillDivider()
                for (app in favorites) key(app.appKey) {
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(13.dp))
                        .semantics { contentDescription = app.label }
                        .clickable {
                            ui.dexSettingsFocused = false
                            launchOrToggleDockAppAction(ctx, scope, ui, scene, app.pkg, app.activityClass, app.userId)
                        }, contentAlignment = Alignment.Center) {
                        MultitaskIcon(app.pkg, app.userId, app.profileType, 26.dp)
                    }
                }
            }
            if (layout.pages > 1) {
                val page = stringResource(R.string.multitask_page, layout.page + 1, layout.pages)
                Box(Modifier.size(56.dp, 44.dp).clip(OpalShapes.compact).background(OpalPalette.ChipActiveFill)
                    .semantics { contentDescription = page }
                    .clickable { ui.multitask.page = (layout.page + 1) % layout.pages }, contentAlignment = Alignment.Center) {
                    OpalText("${layout.page + 1}/${layout.pages} ›", color = OpalPalette.AccentBlue, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (!topBarVisible && width > 610.dp) {
                OpalText(tray.clockText, Modifier.padding(horizontal = 9.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                if (tray.batteryPct >= 0) OpalText("${tray.batteryPct}%", fontSize = 11.sp, color = OpalPalette.TextSecondary)
            }
            if (width >= 405.dp) MultitaskButton(ChromeGlyph.EXPOSE, stringResource(R.string.taskbar_recents)) {
                ui.openExposeOverview()
            }
            MultitaskButton(ChromeGlyph.CONTROL_CENTER, stringResource(R.string.taskbar_cc_title)) {
                ui.dismissAllPopovers()
                ui.controlCenterAnchor = PopoverAnchorSource.TOP_BAR
                ui.controlCenterInitialTab = 0
                ui.showControlCenter = true
            }
        }
        if (layout.primary == null) {
            Box(Modifier.multitaskSlot(layout.main), contentAlignment = Alignment.Center) {
                Column(Modifier.widthIn(max = 350.dp).liquidGlassSurface(OpalShapes.panel)
                    .clickable { ui.toggleAppPicker() }.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    OpalGlyphIcon(ChromeGlyph.APPS_GRID, OpalPalette.AccentBlue, 28.dp)
                    OpalText(stringResource(R.string.multitask_open), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    OpalText(stringResource(R.string.multitask_hint), fontSize = 12.sp, color = OpalPalette.TextSecondary,
                        textAlign = TextAlign.Center)
                }
            }
        }
        MultitaskDragBadge(ui, layout, byId)
    }
}
