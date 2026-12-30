package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.prefs.WorkspaceBarsStore

import android.widget.Toast
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.sendWindowActionAsyncImpl
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.external.ExternalTrackpadBridge
import io.github.lengsukq.opaldesk.prefs.AppPrefs
import io.github.lengsukq.opaldesk.prefs.WallpaperStorage
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.protocol.CompositorGeometry
import io.github.lengsukq.opaldesk.settings.DexSettingsCategory
import io.github.lengsukq.opaldesk.ui.OpalPalette
import io.github.lengsukq.opaldesk.ui.OpalSpotlightController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import io.github.lengsukq.opaldesk.l10n.packString

// Keep only the anchor for drawing after dismissal, not a stale menu action.
@Composable
private fun RetiringMenuAnchor(
    anchor: Offset?,
    content: @Composable (Offset, Boolean, () -> Float) -> Unit,
) {
    KeepPanelForExit(anchor != null) { opacity ->
        var lastAnchor by remember { mutableStateOf(anchor) }
        SideEffect { if (anchor != null) lastAnchor = anchor }
        (anchor ?: lastAnchor)?.let { content(it, anchor != null, opacity) }
    }
}

@Composable
internal fun WorkspaceContextMenusHost(
    ui: WorkspaceUiState,
    spotlightController: OpalSpotlightController,
    canvasW: Int,
    canvasH: Int,
    densityVal: Float,
    effectiveDockInsetDp: Float,
    effectiveTopBarDp: Float = CompositorGeometry.TOP_BAR_DP,
    canControlPhoneTrackpad: Boolean,
    onPickCustomWallpaper: () -> Unit,
    onOpenConsole: () -> Unit,
) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberDesktopCommandScope()
    val multitaskLauncher = rememberMultitaskLauncher(ui)

    // Built-in Desktop "使用指南" Icon Right-Click / Long-Press Context Menu
    RetiringMenuAnchor(ui.guideIconMenuPos) { pos, visible, opacity ->
        val menuW = with(density) { 214.dp.toPx() }.roundToInt()
        val menuH = with(density) { 112.dp.toPx() }.roundToInt()
        val (xPx, yPx) = CompositorGeometry.computeAnchoredMenuPosition(
            anchorX = pos.x.roundToInt(),
            anchorY = pos.y.roundToInt(),
            menuW = menuW,
            menuH = menuH,
            canvasW = canvasW,
            canvasH = canvasH,
            density = densityVal,
            topBarDp = effectiveTopBarDp,
        )
        PanelExitLayer(
            visible, opacity, Modifier.zIndex(10_026f).offset { IntOffset(xPx, yPx) },
        ) {
            if (visible) io.github.lengsukq.opaldesk.ui.GuideIconContextMenu(
                onOpenGuide = { ui.showFeatureGuide = true },
                onHideFromDesktop = {
                    AppPrefs.setDesktopGuideIconVisible(ctx, false)
                    Toast.makeText(
                        ctx,
                        ctx.packString(R.string.workspace_guide_hidden_toast),
                        Toast.LENGTH_SHORT,
                    ).show()
                },
                onDismiss = { ui.guideIconMenuPos = null },
            )
        }
    }

    // Desktop Wallpaper Right-Click / Long-Press Context Menu (anchored right at cursor)
    RetiringMenuAnchor(ui.wallpaperMenuPos) { pos, visible, opacity ->
        val wallpaperPreset by AppPrefs.wallpaperPresetFlow.collectAsState()
        val customWallpaperPath by AppPrefs.customWallpaperPathFlow.collectAsState()
        val showDesktopGuideIcon by AppPrefs.showDesktopGuideIconFlow.collectAsState()
        val topBarVisible = WorkspaceBarsStore.topBarVisible()
        val phoneTrackpadVisible by ExternalTrackpadBridge.phoneTrackpadVisibleFlow.collectAsState()

        val isCurrentlyDark = OpalPalette.isDark
        val menuW = with(density) { 252.dp.toPx() }.roundToInt()
        val baseMenuDp = ((if (customWallpaperPath.isNotBlank()) 524f else 488f) +
            (if (canControlPhoneTrackpad) 38f else 0f) +
            (if (!showDesktopGuideIcon) 38f else 0f)).coerceAtMost(590f)
        val menuH = with(density) { baseMenuDp.dp.toPx() }.roundToInt()
        val (xPx, yPx) = CompositorGeometry.computeAnchoredMenuPosition(
            anchorX = pos.x.roundToInt(),
            anchorY = pos.y.roundToInt(),
            menuW = menuW,
            menuH = menuH,
            canvasW = canvasW,
            canvasH = canvasH,
            density = densityVal,
            topBarDp = effectiveTopBarDp,
        )
        PanelExitLayer(
            visible, opacity, Modifier.zIndex(10_025f).offset { IntOffset(xPx, yPx) },
        ) {
            if (visible) DesktopWallpaperContextMenu(
                wallpaperPreset = wallpaperPreset,
                hasCustomWallpaper = customWallpaperPath.isNotBlank(),
                showPhoneTrackpadAction = canControlPhoneTrackpad,
                phoneTrackpadVisible = phoneTrackpadVisible,
                showDesktopGuideIcon = showDesktopGuideIcon,
                isWidgetEditMode = ui.isWidgetEditMode,
                topBarVisible = topBarVisible,
                onToggleTopBarVisible = {
                    TopMenuBarPolicy.toggleTopBarVisible(ctx, !topBarVisible)
                },
                onOpenWidgetStore = { ui.showWidgetStore = true },
                onOpenDexSettings = {
                    ui.openDexSettings(DexSettingsCategory.APPEARANCE)
                },
                onToggleWidgetEditMode = { ui.isWidgetEditMode = !ui.isWidgetEditMode },
                onOpenSpotlight = {
                    ui.dismissAllPopovers()
                    spotlightController.resetSelection()
                    ui.showSpotlight = true
                },
                onOpenControlCenter = {
                    ui.dismissAllPopovers()
                    ui.controlCenterAnchor = PopoverAnchorSource.DOCK
                    ui.controlCenterInitialTab = 0
                    ui.showControlCenter = true
                },
                onOpenNotifications = {
                    ui.dismissAllPopovers()
                    ui.notificationCenterAnchor = PopoverAnchorSource.DOCK
                    ui.showNotificationCenter = true
                    io.github.lengsukq.opaldesk.notifications.OpalNotificationStore.refreshAccessState(ctx)
                    io.github.lengsukq.opaldesk.notifications.OpalNotificationStore.requestSync()
                },
                onTogglePhoneTrackpad = { togglePhoneTrackpadAction(ctx, phoneTrackpadVisible, onOpenConsole) },
                onSelectPreset = { idx ->
                    WallpaperStorage.clearCustomWallpaper(ctx)
                    AppPrefs.setWallpaperPreset(ctx, idx)
                },
                onPickCustomWallpaper = onPickCustomWallpaper,
                onClearCustomWallpaper = {
                    WallpaperStorage.clearCustomWallpaper(ctx)
                    Toast.makeText(ctx, ctx.packString(R.string.display_wallpaper_restored_toast), Toast.LENGTH_SHORT).show()
                },
                onOpenTilingMenu = {
                    ui.controlCenterAnchor = PopoverAnchorSource.DOCK
                    ui.controlCenterInitialTab = 1
                    ui.showControlCenter = true
                },
                onOpenDockSettings = {
                    ui.openDexSettings(DexSettingsCategory.DOCK)
                },
                onOpenAppDrawer = { ui.showAppDrawer = true },
                onOpenFeatureGuide = { ui.showFeatureGuide = true },
                onRestoreDesktopGuideIcon = {
                    AppPrefs.setDesktopGuideIconVisible(ctx, true)
                    Toast.makeText(ctx, ctx.packString(R.string.workspace_guide_restored_toast), Toast.LENGTH_SHORT).show()
                },
                onToggleLightDark = {
                    val next = if (isCurrentlyDark) AppPrefs.THEME_LIGHT else AppPrefs.THEME_DARK
                    AppPrefs.setThemeMode(ctx, next)
                },
                onOpenConsole = onOpenConsole,
                onExitDesktop = {
                    ui.dismissAllPopovers()
                    ui.showExitSlotModal = true
                },
                onDismiss = { ui.wallpaperMenuPos = null },
            )
        }
    }

    // Header menus live above app surfaces, not inside a clipped TextureView/window.
    ui.windowHeaderMenu?.let { request ->
        val menuScene by BridgeClient.sceneFlow.collectAsState()
        val visible = request.hasVisibleOwner(ui.dexSettingsFocused && ui.canPresentSettings()) { id ->
            menuScene.visibleWindows.any { it.windowId == id }
        }
        LaunchedEffect(visible, request.windowId) {
            if (!visible && ui.windowHeaderMenu === request) ui.windowHeaderMenu = null
        }
        if (visible) {
            WindowHeaderMenuHost(request, canvasW, canvasH, effectiveTopBarDp,
                isCurrent = {
                    ui.windowHeaderMenu === request && request.hasVisibleOwner(ui.dexSettingsFocused && ui.canPresentSettings()) { id ->
                        BridgeClient.sceneFlow.value.visibleWindows.any { it.windowId == id }
                    }
                },
                onDismiss = { if (ui.windowHeaderMenu === request) ui.windowHeaderMenu = null },
            )
        }
    }

    // Unified App Context Menu anchored right at cursor / finger position (auto-flips near edges!)
    ui.contextMenuTarget?.let { opening ->
        val (appKey, win, anchorPos) = opening
        val aboveSpotlight = ui.showSpotlight
        if (aboveSpotlight) {
            Box(
                Modifier.fillMaxSize().zIndex(10_049f)
                    .pointerInput(Unit) { detectTapGestures { ui.dismissSpotlightLayer() } },
            )
        }
        val desktopPkgs by AppPrefs.desktopShortcutsFlow.collectAsState()
        val dockPinnedPkgs by AppPrefs.dockPinnedFlow.collectAsState()

        val (parsedPkg, parsedUid) = io.github.lengsukq.opaldesk.protocol.AppProfileKey.parse(appKey)
        val parsedShortcutId = io.github.lengsukq.opaldesk.protocol.AppProfileKey.parseShortcutId(appKey)
        val appEntry = ui.allApps.firstOrNull { it.appKey == appKey }
        val profileRevision by AppCatalogRepository.revision.collectAsState()
        val requestedRevision = remember(opening) { AppCatalogRepository.revision.value }
        val grants = checkedDesktopProfiles(ctx, if (parsedUid > 0) setOf(parsedUid) else emptySet())
        val session = rememberDockSessionGuard(ui, opening)
        fun profileCurrent() = parsedUid == 0 || (requestedRevision == AppCatalogRepository.revision.value &&
            DockSlotPolicy.canPresent(appKey, parsedUid, ui.allApps.firstOrNull { it.appKey == appKey },
                desktopProfileAvailable(ctx, parsedUid)))
        fun dismissOpening() { if (ui.contextMenuTarget === opening) ui.contextMenuTarget = null }
        if (!session.canClick() || parsedUid > 0 && (profileRevision != requestedRevision ||
                grants != null && !DockSlotPolicy.canPresent(appKey, parsedUid, appEntry, parsedUid in grants))) {
            LaunchedEffect(opening) { dismissOpening() }
            return@let
        }
        if (parsedUid > 0 && grants == null) return@let // checking, not denied
        val targetPkg = appEntry?.pkg ?: win?.pkg ?: parsedPkg
        val targetUserId = appEntry?.userId ?: win?.userId ?: parsedUid
        val targetShortcutId = appEntry?.shortcutId ?: win?.shortcutId ?: parsedShortcutId
        val targetProfileType = appEntry?.profileType ?: win?.profileType.orEmpty()
        val baseLabel = appEntry?.label ?: win?.title ?: targetPkg
        val profileSuffix = if (targetUserId > 0) {
            " · ${AppCatalogRepository.formatProfileBadge(ctx, targetProfileType, targetUserId)}"
        } else {
            ""
        }
        if (ui.multitaskRequested) {
            MultitaskContextMenu(ui, multitaskLauncher, appEntry, win, baseLabel + profileSuffix,
                anchorPos, canvasW, canvasH, appKey in dockPinnedPkgs)
            return@let
        }
        val scene by BridgeClient.sceneFlow.collectAsState()
        val instances = remember(opening) { DockInstanceSet.capture(scene.windows, appKey) }
        val groupOf: (CompositorWindow) -> Int? = { w -> ui.stage.groups?.groups?.firstOrNull { w.windowId in it.windows }?.id }
        val openedGroups = remember(opening) { instances.windows.associate { it.windowId to groupOf(it) } }
        fun selectable(w: CompositorWindow) = !ui.stageRequested || (groupOf(w) != null && groupOf(w) == openedGroups[w.windowId])
        fun current(w: CompositorWindow) = if (!session.ownsWorkspace() || !profileCurrent()) null
            else instances.current(w, BridgeClient.sceneFlow.value.windows)?.takeIf(::selectable)
        fun sourceCheck(w: CompositorWindow): () -> Boolean = { current(w) != null }
        fun focusChosen(w: CompositorWindow) {
            val target = current(w)?.takeIf { session.canClick() } ?: return
            ui.showSpotlight = false
            ui.showAppDrawer = false
            WorkspaceWindowActions.focus(ui, target, sourceCheck(w))
            if (ui.canvasRequested) ui.canvas.revealDockSelection?.invoke(target)
            dismissOpening()
        }
        fun snapChosen(w: CompositorWindow?, presentation: String) {
            val target = w?.let(::current) ?: return
            WorkspaceWindowActions.snap(ui, target, presentation, canvasW, canvasH, densityVal,
                effectiveDockInsetDp, effectiveTopBarDp, sourceCheck(w))
        }
        val originalStillPresent = win == null || instances.current(win, scene.windows) != null
        if (win != null && win.taskVerified && !win.isHibernated && win.displayUniqueId.isNotBlank() && !originalStillPresent) {
            LaunchedEffect(opening) { dismissOpening() }
            return@let
        }
        DockContextMenuLayout(anchorPos, canvasW, canvasH, effectiveTopBarDp,
            Modifier.fillMaxSize().zIndex(if (aboveSpotlight) 10_050f else 10_026f)) {
        TaskbarContextMenuPopover(
            pkg = targetPkg,
            label = baseLabel + profileSuffix,
            window = win,
            isOnDesktop = desktopPkgs.contains(appKey),
            isPinnedToDock = dockPinnedPkgs.contains(appKey),
            dockPinnedCount = dockPinnedPkgs.size,
            stageMode = ui.stageRequested,
            actionAllowed = { session.canClick() && profileCurrent() &&
                (win == null || !win.taskVerified || win.isHibernated || current(win) != null) },
            windowActionsEnabled = win?.let { originalStillPresent && selectable(it) } != false,
            instances = { DockInstanceRows(instances, scene.windows, ::selectable, ::focusChosen) },
            onNewGroup = if (win != null && ui.stageRequested && win.windowId in ui.stage.groups?.active?.windows.orEmpty()) ({
                current(win)?.takeIf { ui.stage.moveRequest == null }?.let {
                    val move = it.windowId to StageTaskGroups.NEW_GROUP_TARGET
                    ui.stage.dockMoveGuard = move to sourceCheck(win)
                    ui.stage.moveRequest = move
                }
            }) else null,
            onFocusOrLaunch = {
                if (win != null) focusChosen(win) else {
                    ui.showSpotlight = false
                    ui.showAppDrawer = false
                    launchNewWorkspaceApp(ctx, scope, ui, targetPkg, appEntry?.activityClass.orEmpty(),
                        targetUserId, targetShortcutId, baseLabel) { session.ownsWorkspace() && profileCurrent() }
                }
            },
            onSnapLeft = { snapChosen(win, BridgeProtocol.Presentation.SNAP_LEFT) },
            onSnapRight = { snapChosen(win, BridgeProtocol.Presentation.SNAP_RIGHT) },
            onMaximize = { snapChosen(win, BridgeProtocol.Presentation.MAXIMIZED) },
            onEditAppDpi = {
                ui.showSpotlight = false
                ui.editingAppDpiTarget = targetPkg to baseLabel
            },
            onToggleDesktopShortcut = {
                val added = AppPrefs.toggleDesktopShortcut(ctx, appKey)
                Toast.makeText(
                    ctx,
                    ctx.getString(
                        if (added) R.string.workspace_desktop_pinned else R.string.workspace_desktop_unpinned,
                    ),
                    Toast.LENGTH_SHORT,
                ).show()
            },
            onToggleDockPin = {
                when (AppPrefs.toggleDockPin(ctx, appKey)) {
                    AppPrefs.DockPinResult.ADDED ->
                        Toast.makeText(ctx, ctx.packString(R.string.workspace_dock_pinned), Toast.LENGTH_SHORT).show()
                    AppPrefs.DockPinResult.REMOVED ->
                        Toast.makeText(ctx, ctx.packString(R.string.workspace_dock_unpinned), Toast.LENGTH_SHORT).show()
                }
            },
            onCloseWindow = {
                win?.let(::current)?.let { target -> BridgeClient.sendWindowActionAsyncImpl(target.windowId,
                    BridgeProtocol.WinAction.CLOSE, stillTargets = { current(target) != null }) }
            },
            onDismiss = { if (ui.contextMenuTarget === opening) ui.contextMenuTarget = null },
        )
        }
    }
}
