package io.github.lengsukq.opaldesk.settings

import io.github.lengsukq.opaldesk.ui.settingSearchHighlight
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.compositor.WorkspaceUiState
import io.github.lengsukq.opaldesk.compositor.DockAppearancePolicy
import io.github.lengsukq.opaldesk.ui.OpalNumericControl
import io.github.lengsukq.opaldesk.external.SlotResolutionPolicy
import io.github.lengsukq.opaldesk.prefs.AppPrefs
import androidx.compose.ui.res.stringResource
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.prefs.DockCustomizationStore
import io.github.lengsukq.opaldesk.prefs.DockPosition
import io.github.lengsukq.opaldesk.prefs.DockSizePreset
import io.github.lengsukq.opaldesk.prefs.OpalLocalePolicy
import io.github.lengsukq.opaldesk.prefs.ProfileConfigStore
import io.github.lengsukq.opaldesk.ui.OpalButton
import io.github.lengsukq.opaldesk.ui.OpalPalette
import io.github.lengsukq.opaldesk.ui.OpalSegmentedRow
import io.github.lengsukq.opaldesk.ui.OpalStatusBadge
import io.github.lengsukq.opaldesk.ui.OpalSwitchRow
import io.github.lengsukq.opaldesk.ui.observeDesktopStartupModeLock
import io.github.lengsukq.opaldesk.ui.desktopStartupModeLockHint
import io.github.lengsukq.opaldesk.ui.hostWorkspaceModeLabel
import io.github.lengsukq.opaldesk.ui.OpalText
import kotlin.math.roundToInt

@Composable
internal fun DexAppearanceSettingsSection(
    bridge: BridgeClient,
    uiState: WorkspaceUiState,
    isZh: Boolean,
    onOpenWidgetStore: () -> Unit,
    onToggleWidgetEdit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val languagePref by AppPrefs.languagePrefFlow.collectAsState()
    val autoEnterDex by AppPrefs.autoEnterDexFlow.collectAsState()
    val profileState by ProfileConfigStore.stateFlow.collectAsState()
    val scene by bridge.sceneFlow.collectAsState()

    DexSettingsGroupCard(
        settingId = SettingId.PROFILE_SLOTS,
        title = SettingId.PROFILE_SLOTS.title(isZh),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            profileState.slots.forEach { slot ->
                val active = slot.id == profileState.activeSlotId
                DexSettingsInlineChip(
                    label = "${slot.id + 1}",
                    selected = active,
                    onClick = {
                        bridge.switchProfileSlotAndApplyDisplayAsync(ctx, slot.id) { loaded ->
                            Toast.makeText(
                                ctx,
                                if (isZh) "已切换到槽位 ${loaded.id + 1} · ${loaded.name}" else "Switched to Slot ${loaded.id + 1} · ${loaded.name}",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        val activeSlot = profileState.activeSavedSlot
        val slotResBadge = SlotResolutionPolicy.formatSlotResolutionBadge(activeSlot, isZh, compact = true)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                OpalText(
                    text = if (isZh) "当前槽位：${activeSlot.id + 1} · ${activeSlot.name}" else "Active Slot: ${activeSlot.id + 1} · ${activeSlot.name}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
                OpalText(
                    text = if (profileState.hasUnsavedChanges) {
                        if (isZh) "$slotResBadge · 有未保存的实时调整" else "$slotResBadge · Unsaved live tweaks"
                    } else {
                        if (isZh) "$slotResBadge · 已保存 ${activeSlot.savedLayout.size} 个窗口布局" else "$slotResBadge · ${activeSlot.savedLayout.size} saved windows"
                    },
                    fontSize = 11.5.sp,
                    color = if (profileState.hasUnsavedChanges) OpalPalette.AccentAmber else OpalPalette.TextSecondary,
                )
            }
            OpalButton(
                label = if (isZh) "保存到当前槽位" else "Save Slot",
                compact = true,
                filled = profileState.hasUnsavedChanges,
                enabled = !uiState.stage.busy,
                onClick = {
                    val mode = io.github.lengsukq.opaldesk.prefs.WorkspaceLaunchMode.valueOf(uiState.workMode.name)
                    val settled = uiState.memory.settled() &&
                        io.github.lengsukq.opaldesk.compositor.WorkspaceSnapshotPolicy.stable(scene, mode)
                    val desktop = scene.takeIf {
                        settled && !uiState.stageRequested && !uiState.multitaskRequested && it.windows.isNotEmpty()
                    }
                    val stage = if (settled) io.github.lengsukq.opaldesk.compositor.captureStageSlot(uiState, scene, ctx) else null
                    ProfileConfigStore.saveWorkingToSlot(
                        ctx = ctx,
                        targetSlotId = profileState.activeSlotId,
                        scene = desktop,
                        saveCurrentLayout = desktop != null || stage != null,
                        stageSnapshot = stage,
                        workspaceMode = mode,
                    )
                    Toast.makeText(
                        ctx,
                        if (isZh) "已保存到槽位 ${profileState.activeSlotId + 1}" else "Saved to Slot ${profileState.activeSlotId + 1}",
                        Toast.LENGTH_SHORT,
                    ).show()
                },
            )
        }
        OpalText(SettingId.STARTUP_MODE.title(isZh), modifier = Modifier.settingSearchHighlight(SettingId.STARTUP_MODE),
            fontSize = 12.5.sp, color = OpalPalette.TextSecondary)
        val modeLock = observeDesktopStartupModeLock()
        if (modeLock.locked) {
            OpalText(hostWorkspaceModeLabel(activeSlot.startupMode), fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold)
            OpalText(desktopStartupModeLockHint(modeLock), fontSize = 11.sp, color = OpalPalette.TextSecondary)
        } else {
            val modes = io.github.lengsukq.opaldesk.prefs.WorkspaceLaunchMode.entries
            OpalSegmentedRow(
                options = modes.map { hostWorkspaceModeLabel(it) },
                selectedIndex = modes.indexOf(activeSlot.startupMode).coerceAtLeast(0),
                onSelect = { index -> modes.getOrNull(index)?.let {
                    ProfileConfigStore.persistSlotStartupMode(ctx, activeSlot.id, it)
                } },
            )
        }
        io.github.lengsukq.opaldesk.ui.WorkspaceMemoryButton(
            slot = activeSlot,
            initialMode = io.github.lengsukq.opaldesk.prefs.WorkspaceLaunchMode.valueOf(uiState.workMode.name),
            modifier = Modifier.settingSearchHighlight(SettingId.AUTO_RESTORE),
        )
        OpalSwitchRow(
            modifier = Modifier.settingSearchHighlight(SettingId.KEEP_LAYOUT),
            title = SettingId.KEEP_LAYOUT.title(isZh),
            subtitle = if (isZh) "当前槽位的整套布局；单个窗口的位置和大小会自动记忆。" else "Save this profile’s layout. Individual app size and position are remembered separately.",
            checked = profileState.workingConfig.keepLayoutOnExit,
            onCheckedChange = { ProfileConfigStore.setWorkingKeepLayoutOnExit(it) },
        )
    }
    DexSettingsGroupCard(
        title = if (isZh) "自动启动与匹配" else "Automatic startup",
        subtitle = if (isZh) "所有槽位共用" else "Shared across profiles",
    ) {
        OpalSwitchRow(
            modifier = Modifier.settingSearchHighlight(SettingId.AUTO_MATCH),
            title = SettingId.AUTO_MATCH.title(isZh),
            subtitle = "",
            checked = profileState.autoMatchTargetSlot,
            onCheckedChange = { ProfileConfigStore.setAutoMatchTargetSlot(ctx, it) },
        )
        OpalSwitchRow(
            modifier = Modifier.settingSearchHighlight(SettingId.AUTO_DEX),
            title = stringResource(R.string.settings_auto_dex_title),
            subtitle = stringResource(R.string.settings_auto_dex_sub),
            checked = autoEnterDex,
            onCheckedChange = { AppPrefs.setAutoEnterDexEnabled(ctx, it) },
        )
    }

    val canEdit = !uiState.stageRequested && !uiState.multitaskRequested
    DexSettingsGroupCard(
        settingId = SettingId.WIDGETS,
        title = SettingId.WIDGETS.title(isZh),
        subtitle = if (canEdit) "" else if (isZh) "切回 DeX 桌面后可编辑桌面小组件。" else "Switch to DeX desktop to edit widgets.",
    ) {
        DexSettingsActionRow(
            settingId = SettingId.WIDGET_STORE,
            title = SettingId.WIDGET_STORE.title(isZh),
            subtitle = "",
            enabled = !uiState.stageRequested,
            actionLabel = if (isZh) "打开" else "Open",
            filled = true,
            onClick = {
                onDismiss()
                onOpenWidgetStore()
            },
        )
        DexSettingsDivider()
        DexSettingsActionRow(
            settingId = SettingId.EDIT_DESKTOP,
            title = SettingId.EDIT_DESKTOP.title(isZh),
            subtitle = "",
            enabled = canEdit || uiState.isWidgetEditMode,
            actionLabel = if (uiState.isWidgetEditMode) {
                if (isZh) "退出编辑" else "Done"
            } else {
                if (isZh) "开始编辑" else "Edit"
            },
            accent = if (uiState.isWidgetEditMode) OpalPalette.AccentEmerald else OpalPalette.AccentCyan,
            onClick = {
                onDismiss()
                onToggleWidgetEdit()
            },
        )
    }

    DesktopAppSettings(isZh)

    DexSettingsGroupCard(
        settingId = SettingId.LANGUAGE,
        title = SettingId.LANGUAGE.title(isZh),
    ) {
        val langOptions = listOf(OpalLocalePolicy.LANG_SYSTEM, OpalLocalePolicy.LANG_ZH_CN, OpalLocalePolicy.LANG_EN)
        val selectedIdx = langOptions.indexOf(OpalLocalePolicy.normalizeLanguagePref(languagePref)).coerceAtLeast(0)
        OpalSegmentedRow(
            options = if (isZh) listOf("跟随系统", "简体中文", "English") else listOf("System", "简体中文", "English"),
            selectedIndex = selectedIdx,
            onSelect = { idx ->
                val chosen = langOptions.getOrElse(idx) { OpalLocalePolicy.LANG_SYSTEM }
                if (chosen != OpalLocalePolicy.normalizeLanguagePref(languagePref)) {
                    OpalLocalePolicy.applyRuntimeLocale(ctx, chosen)
                }
            },
        )
    }
}

@Composable
private fun DesktopAppSettings(isZh: Boolean) {
    val ctx = LocalContext.current
    val sortByUsage by AppPrefs.sortAppsByUsageFlow.collectAsState()
    val showGuideIcon by AppPrefs.showDesktopGuideIconFlow.collectAsState()
    val showDexSettingsIcon by AppPrefs.showDesktopDexSettingsIconFlow.collectAsState()
    DexSettingsGroupCard(
        settingId = SettingId.MAINTENANCE,
        title = SettingId.MAINTENANCE.title(isZh),
    ) {
        OpalSwitchRow(
            modifier = Modifier.settingSearchHighlight(SettingId.SORT_APPS),
            title = SettingId.SORT_APPS.title(isZh),
            subtitle = "",
            checked = sortByUsage,
            onCheckedChange = { AppPrefs.setSortAppsByUsage(ctx, it) },
        )
        OpalSwitchRow(
            modifier = Modifier.settingSearchHighlight(SettingId.GUIDE_ICON),
            title = SettingId.GUIDE_ICON.title(isZh),
            subtitle = "",
            checked = showGuideIcon,
            onCheckedChange = { AppPrefs.setDesktopGuideIconVisible(ctx, it) },
        )
        OpalSwitchRow(
            modifier = Modifier.settingSearchHighlight(SettingId.SETTINGS_ICON),
            title = stringResource(R.string.settings_dex_settings_icon_title),
            subtitle = stringResource(R.string.settings_dex_settings_icon_sub),
            checked = showDexSettingsIcon,
            onCheckedChange = { AppPrefs.setDesktopDexSettingsIconVisible(ctx, it) },
        )
    }
}

@Composable
internal fun DexDockSettingsSection(uiState: WorkspaceUiState, isZh: Boolean) {
    val ctx = LocalContext.current
    val config by DockCustomizationStore.observe(ctx).collectAsState()
    val dockVisible by AppPrefs.dockVisibleFlow.collectAsState()
    val topBarVisible by AppPrefs.topBarVisibleFlow.collectAsState()
    val canChangePosition = DockCustomizationStore.canChangePosition(dockVisible, config.orbMode)
    val effectivePos = DockCustomizationStore.resolveEffectivePosition(config.position, config.orbMode, topBarVisible)
    val disabledPositionIndices = when {
        !canChangePosition -> DockPosition.entries.indices.toSet()
        topBarVisible -> setOf(DockPosition.entries.indexOf(DockPosition.TOP))
        else -> emptySet()
    }

    DexSettingsGroupCard(
        settingId = SettingId.DOCK_POSITION,
        title = SettingId.DOCK_POSITION.title(isZh),
        subtitle = when {
            uiState.stageRequested -> if (isZh) "台前调度可单独控制顶栏与 Dock，见「窗口与多任务」中的台前调度布局。"
                else "Stage Manager overrides bar visibility. See Stage Manager layout in Windows & Multitasking."
            uiState.multitaskRequested -> if (isZh) "多任务模式不显示 Dock。这里调整的是 DeX 桌面。"
                else "Multitasking hides the Dock. These changes apply to the DeX desktop."
            else -> if (isZh) "所有槽位共用" else "Shared across profiles"
        },
    ) {
        OpalSwitchRow(
            title = SettingId.TOP_VISIBLE.title(isZh), subtitle = "", checked = topBarVisible,
            modifier = Modifier.settingSearchHighlight(SettingId.TOP_VISIBLE),
            onCheckedChange = { io.github.lengsukq.opaldesk.compositor.TopMenuBarPolicy.toggleTopBarVisible(ctx, it) },
        )
        OpalSwitchRow(
            title = SettingId.DOCK_VISIBLE.title(isZh), subtitle = "", checked = dockVisible,
            modifier = Modifier.settingSearchHighlight(SettingId.DOCK_VISIBLE),
            onCheckedChange = { AppPrefs.setDockVisible(ctx, it) },
        )
        DexSettingsDivider()
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            OpalText(
                modifier = Modifier.settingSearchHighlight(SettingId.DOCK_EDGE),
                text = SettingId.DOCK_EDGE.title(isZh),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = if (canChangePosition) OpalPalette.TextSecondary else OpalPalette.TextMuted,
            )
            if (!canChangePosition) {
                OpalStatusBadge(
                    label = if (!dockVisible) {
                        if (isZh) "请先开启 Dock" else "Enable Dock first"
                    } else {
                        if (isZh) "小白点模式已启用" else "Orb mode active"
                    },
                    color = OpalPalette.AccentAmber,
                )
            } else if (topBarVisible) {
                OpalStatusBadge(
                    label = if (isZh) "顶栏开启时不可置顶" else "Top edge in use",
                    color = OpalPalette.AccentAmber,
                )
            }
        }
        Box(modifier = Modifier.fillMaxWidth().alpha(if (canChangePosition) 1f else 0.42f)) {
            OpalSegmentedRow(
                options = if (isZh) listOf("底部", "顶部", "左侧", "右侧") else listOf("Bottom", "Top", "Left", "Right"),
                selectedIndex = DockPosition.entries.indexOf(effectivePos).coerceAtLeast(0),
                disabledIndices = disabledPositionIndices,
                onDisabledSelect = {
                    if (!canChangePosition) return@OpalSegmentedRow
                    Toast.makeText(
                        ctx,
                        if (isZh) "已开启顶部菜单栏，Dock 不可置顶（关闭顶栏后可选择）"
                        else "Top Bar is active — turn it off to place Dock at Top",
                        Toast.LENGTH_SHORT,
                    ).show()
                },
                onSelect = { idx ->
                    if (!canChangePosition) return@OpalSegmentedRow
                    val pos = DockPosition.entries.getOrElse(idx) { DockPosition.BOTTOM }
                    if (!DockCustomizationStore.setPositionIfAllowed(ctx, pos, topBarVisible)) {
                        Toast.makeText(
                            ctx,
                            if (isZh) "已开启顶部菜单栏，Dock 不可置顶（关闭顶栏后可选择）"
                            else "Top Bar is active — turn it off to place Dock at Top",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
            )
        }
    }

    DexDockLivePreviewCard(config = config, topBarVisible = topBarVisible, isZh = isZh)

    DexSettingsGroupCard(
        settingId = SettingId.DOCK_STYLE,
        title = SettingId.DOCK_STYLE.title(isZh),
    ) {
        OpalText(
            modifier = Modifier.settingSearchHighlight(SettingId.DOCK_SIZE),
            text = SettingId.DOCK_SIZE.title(isZh),
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = OpalPalette.TextSecondary,
        )
        OpalSegmentedRow(
            options = if (isZh) listOf("紧凑", "标准", "大号") else listOf("Compact", "Standard", "Large"),
            selectedIndex = DockSizePreset.entries.indexOf(config.sizePreset),
            onSelect = { idx ->
                val preset = DockSizePreset.entries.getOrElse(idx) { DockSizePreset.STANDARD }
                DockCustomizationStore.selectSizePreset(ctx, preset)
            },
        )
        val dockScale by AppPrefs.dockScaleFlow.collectAsState()
        val effectiveScale = DockAppearancePolicy.effectiveScale(dockScale, config.sizePreset)
        OpalNumericControl(
            value = effectiveScale,
            range = DockAppearancePolicy.MIN_SCALE..DockAppearancePolicy.MAX_SCALE,
            defaultValue = DockAppearancePolicy.DEFAULT_SCALE, suffix = "%", displayFactor = 100f, decimals = 1,
            onCommit = { DockCustomizationStore.setCustomScale(ctx, it) },
        )
        Spacer(Modifier.height(4.dp))
        OpalText(
            modifier = Modifier.settingSearchHighlight(SettingId.DOCK_GLASS),
            text = SettingId.DOCK_GLASS.title(isZh),
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = OpalPalette.TextSecondary,
        )
        DockFinishPreview(config, isZh) { style ->
            DockCustomizationStore.update(ctx) { it.copy(glassStyle = style) }
            AppPrefs.setDockOpacity(ctx, config.copy(glassStyle = style).toDockOpacity())
        }
        OpalSwitchRow(
            modifier = Modifier.settingSearchHighlight(SettingId.DOCK_PILL),
            title = SettingId.DOCK_PILL.title(isZh),
            subtitle = "",
            checked = config.floatingStyle,
            onCheckedChange = { enabled ->
                DockCustomizationStore.update(ctx) { it.copy(floatingStyle = enabled) }
            },
        )
    }

    DexSettingsGroupCard(
        title = if (isZh) "Dock 行为" else "Dock Behavior",
    ) {
        OpalSwitchRow(
            modifier = Modifier.settingSearchHighlight(SettingId.DOCK_HIDE),
            title = SettingId.DOCK_HIDE.title(isZh),
            subtitle = "",
            checked = config.autoHide,
            onCheckedChange = { enabled ->
                DockCustomizationStore.update(ctx) { it.copy(autoHide = enabled) }
            },
        )
        if (config.autoHide) {
            DexSettingsDivider()
            val delaySec = config.clampedAutoHideDelaySec()
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                OpalText(
                    text = if (isZh) "自动隐藏时长（2–10 秒）" else "Auto-hide Delay (2–10s)",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                )
                OpalStatusBadge(label = "${delaySec}s", color = OpalPalette.AccentBlue)
            }
            io.github.lengsukq.opaldesk.ui.OpalNumericControl(
                value = delaySec.toFloat(),
                range = io.github.lengsukq.opaldesk.compositor.DockAppearancePolicy.MIN_AUTO_HIDE_DELAY_SEC.toFloat()..
                    io.github.lengsukq.opaldesk.compositor.DockAppearancePolicy.MAX_AUTO_HIDE_DELAY_SEC.toFloat(),
                defaultValue = 3f, suffix = " s", step = 1f,
                onCommit = { next -> DockCustomizationStore.update(ctx) { it.copy(autoHideDelaySec = next.roundToInt()) } },
            )
        }
        DexSettingsDivider()
        // Keep the existing settings search target even though the controls now live under behavior.
        OpalText(
            modifier = Modifier.settingSearchHighlight(SettingId.DOCK_ELEMENTS),
            text = SettingId.DOCK_ELEMENTS.title(isZh),
            fontSize = 12.5.sp, color = OpalPalette.TextSecondary,
        )
        OpalSwitchRow(
            modifier = Modifier.settingSearchHighlight(SettingId.DOCK_RUNNING),
            title = SettingId.DOCK_RUNNING.title(isZh),
            subtitle = "",
            checked = config.showRunningApps,
            onCheckedChange = { enabled ->
                DockCustomizationStore.update(ctx) { it.copy(showRunningApps = enabled) }
            },
        )
        OpalSwitchRow(
            modifier = Modifier.settingSearchHighlight(SettingId.DOCK_DOTS),
            title = SettingId.DOCK_DOTS.title(isZh),
            subtitle = "",
            checked = config.showRunningDots,
            onCheckedChange = { enabled ->
                DockCustomizationStore.update(ctx) { it.copy(showRunningDots = enabled) }
            },
        )
    }

    DexTopBarAppearanceSettings(isZh)
    DexBarLayoutEditor(isZh)

    DexSettingsGroupCard(
        settingId = SettingId.ORB,
        title = SettingId.ORB.title(isZh),
        subtitle = if (config.orbMode) {
            if (isZh) "已开启 · 关闭后恢复 Dock" else "On · Turn off to restore the Dock"
        } else if (isZh) "用悬浮球代替 Dock" else "Replace the Dock with a floating orb",
    ) {
        OpalSwitchRow(
            modifier = Modifier.settingSearchHighlight(SettingId.ORB_ENABLE),
            title = SettingId.ORB_ENABLE.title(isZh),
            subtitle = "",
            checked = config.orbMode,
            onCheckedChange = { enabled ->
                DockCustomizationStore.update(ctx) { it.copy(orbMode = enabled) }
            },
        )
        DexSettingsDivider()
        val orbOpacity = config.clampedOrbOpacity()
        val opacityPct = (orbOpacity * 100f).roundToInt().coerceIn(25, 100)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            OpalText(
                modifier = Modifier.settingSearchHighlight(SettingId.ORB_OPACITY),
                text = SettingId.ORB_OPACITY.title(isZh),
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
            )
            OpalStatusBadge(label = "$opacityPct%", color = OpalPalette.AccentBlue)
        }
        io.github.lengsukq.opaldesk.ui.OpalNumericControl(
            value = orbOpacity, range = .25f..1f, defaultValue = .86f, suffix = "%", displayFactor = 100f, decimals = 1,
            onCommit = { next -> DockCustomizationStore.update(ctx) { it.copy(orbOpacity = next) } },
        )
        OpalSwitchRow(
            modifier = Modifier.settingSearchHighlight(SettingId.ORB_SNAP),
            title = SettingId.ORB_SNAP.title(isZh),
            subtitle = "",
            checked = config.orbSnapToEdge,
            onCheckedChange = { enabled ->
                DockCustomizationStore.update(ctx) { it.copy(orbSnapToEdge = enabled) }
            },
        )
        OpalSwitchRow(
            modifier = Modifier.settingSearchHighlight(SettingId.ORB_HOVER),
            title = SettingId.ORB_HOVER.title(isZh),
            subtitle = "",
            checked = config.orbHoverExpand,
            onCheckedChange = { enabled ->
                DockCustomizationStore.update(ctx) { it.copy(orbHoverExpand = enabled) }
            },
        )
        OpalSwitchRow(
            modifier = Modifier.settingSearchHighlight(SettingId.ORB_DIM),
            title = SettingId.ORB_DIM.title(isZh),
            subtitle = "",
            checked = config.orbIdleDim,
            onCheckedChange = { enabled ->
                DockCustomizationStore.update(ctx) { it.copy(orbIdleDim = enabled) }
            },
        )
    }

    DexSettingsGroupCard(
        title = if (isZh) "恢复 Dock 设置" else "Restore Dock Settings",
    ) {
        var confirmReset by remember { mutableStateOf(false) }
        if (!confirmReset) {
            DexSettingsActionRow(
                settingId = SettingId.DOCK_RESET,
                title = SettingId.DOCK_RESET.title(isZh),
                subtitle = if (isZh) "将替换当前 Dock 的布局和外观。" else "Replaces your current Dock layout and appearance.",
                actionLabel = if (isZh) "恢复默认…" else "Reset…",
                accent = OpalPalette.AccentAmber,
                onClick = { confirmReset = true },
            )
        } else {
            OpalText(
                text = if (isZh) "确定用默认设置替换当前 Dock 配置？" else "Replace the current Dock configuration with its defaults?",
                color = OpalPalette.TextSecondary,
                fontSize = 13.sp,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OpalButton(
                    label = stringResource(android.R.string.cancel),
                    filled = false, compact = true, modifier = Modifier.weight(1f),
                    onClick = { confirmReset = false },
                )
                OpalButton(
                    label = if (isZh) "恢复默认" else "Reset Dock",
                    accent = OpalPalette.AccentAmber, compact = true, modifier = Modifier.weight(1f),
                    onClick = {
                        confirmReset = false
                        DockCustomizationStore.reset(ctx)
                        AppPrefs.resetDockAppearance(ctx)
                        io.github.lengsukq.opaldesk.bar.BarLayoutStore.reset(ctx, io.github.lengsukq.opaldesk.bar.BarKind.DOCK)
                        Toast.makeText(ctx, if (isZh) "已恢复默认 Dock 配置" else "Dock settings reset to defaults", Toast.LENGTH_SHORT).show()
                    },
                )
            }
        }
    }
}
