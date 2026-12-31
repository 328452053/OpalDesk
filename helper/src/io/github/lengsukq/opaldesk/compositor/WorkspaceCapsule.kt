package io.github.lengsukq.opaldesk.compositor

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.github.lengsukq.opaldesk.ui.*
import kotlin.math.roundToInt

internal enum class CapsuleAction(val cn: String, val en: String, val glyph: ChromeGlyph) {
    APPS("应用列表", "Apps", ChromeGlyph.APPS_GRID),
    OVERVIEW("窗口总览", "Overview", ChromeGlyph.EXPOSE),
    PREVIOUS("上个模式", "Previous mode", ChromeGlyph.BACK),
    CONTROLS("控制中心", "Controls", ChromeGlyph.CONTROL_CENTER),
    SHELF("中转站", "Shelf", ChromeGlyph.FILE_SHELF),
    SEARCH("搜索", "Search", ChromeGlyph.SEARCH),
    MODES("工作模式", "Modes", ChromeGlyph.STAGE_MANAGER),
    CYCLE("轮换模式", "Cycle modes", ChromeGlyph.STAGE_MANAGER);

    companion object {
        fun decode(raw: String?) = raw.orEmpty().split(',').mapNotNull { name ->
            entries.find { it.name == name }
        }.distinct().take(4).ifEmpty { entries.take(4) }
    }
}

@Composable
private fun capsulePrefs(): SharedPreferences {
    val ctx = LocalContext.current
    return remember(ctx) { ctx.getSharedPreferences("workspace_capsule", Context.MODE_PRIVATE) }
}

@Composable
private fun enabled(prefs: SharedPreferences): Boolean {
    var value by remember(prefs) { mutableStateOf(prefs.getBoolean("enabled", false)) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { p, _ -> value = p.getBoolean("enabled", false) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return value
}

@Composable
internal fun CapsuleSetting() {
    val prefs = capsulePrefs()
    val zh = LocalConfiguration.current.locales[0].language == "zh"
    OpalSwitchRow(if (zh) "快捷胶囊" else "Quick capsule",
        if (zh) "拖动贴边，长按编辑常用操作" else "Drag to dock, hold to edit actions",
        enabled(prefs), { prefs.edit().putBoolean("enabled", it).apply() })
}

@Composable
internal fun WorkspaceCapsule(ui: WorkspaceUiState, connected: Boolean, width: Int, height: Int, insets: DockEdgeInsetsDp) {
    val prefs = capsulePrefs()
    if (!enabled(prefs) || ui.hasAnyOpenOverlay() || ui.isWidgetEditMode || ui.multitask.pickerOpen) return
    val zh = LocalConfiguration.current.locales[0].language == "zh"
    val density = LocalDensity.current.density
    val rail = ui.stage.railPlan?.takeIf { ui.stageRequested && !it.horizontal }
    var right by remember { mutableStateOf(prefs.getBoolean("right", true)) }
    var fraction by remember { mutableFloatStateOf(prefs.getFloat("y", .62f)) }
    var drag by remember(width, height) { mutableStateOf<Offset?>(null) }
    var actions by remember { mutableStateOf(CapsuleAction.decode(prefs.getString("actions", null))) }
    var open by remember(ui.workMode) { mutableStateOf(false) }
    var edit by remember(ui.workMode) { mutableStateOf(false) }
    var modes by remember(ui.workMode) { mutableStateOf(false) }
    var horizontal by remember { mutableStateOf(prefs.getBoolean("horizontal", false)) }
    var rotation by remember { mutableStateOf(capsuleModes(prefs.getString("rotation", null))) }
    val canSwitch = ui.canSelectSessionMode(connected) && !ui.memory.switching
    val left = (insets.left + 4f) * density
    val end = (width - (insets.right + 44f) * density).coerceAtLeast(left)
    val ime = WindowInsets.ime.getBottom(LocalDensity.current).toFloat()
    val top = (maxOf(ui.windowTopInsetDp, insets.top, if (ui.multitask.browsing != null) 44f else 0f) + 4f) * density
    val bottom = (height - maxOf(ime, insets.bottom * density) - 52f * density).coerceAtLeast(top)
    val origin = Offset(if (rail?.let { !it.right } ?: right) end else left, top + fraction * (bottom - top))
    DisposableEffect(ui, open) {
        ui.capsuleDockOpen = open
        onDispose {
            if (open) {
                ui.capsuleDockOpen = false
                ui.orbDockCollapsePulse = android.os.SystemClock.uptimeMillis()
            }
        }
    }
    fun close() { open = false; edit = false; modes = false }
    fun run(action: CapsuleAction) {
        close()
        when (action) {
            CapsuleAction.APPS -> ui.toggleAppPicker()
            CapsuleAction.OVERVIEW -> ui.openExposeOverview()
            CapsuleAction.PREVIOUS -> ui.selectSessionMode(ui.previousMode)
            CapsuleAction.CONTROLS -> { ui.controlCenterAnchor = PopoverAnchorSource.DOCK; ui.showControlCenter = true }
            CapsuleAction.SHELF -> ui.toggleFileShelf()
            CapsuleAction.SEARCH -> ui.showSpotlight = true
            CapsuleAction.MODES -> modes = true
            CapsuleAction.CYCLE -> if (canSwitch) ui.selectSessionMode(nextCapsuleMode(rotation, ui.workMode))
        }
    }
    Box(Modifier.fillMaxSize().zIndex(10_016f)) {
        if (open || edit || modes) {
            Box(Modifier.fillMaxSize().padding(bottom = 92.dp).pointerInput(Unit) { detectTapGestures { close() } })
            val needed = (actions.size + 1) * 48f + 12f
            val inline = !edit && !modes && horizontal && end - left >= (needed + 4f) * density
            val safeWidth = ((end - left) / density + 40f).coerceAtLeast(40f)
            val w = (if (edit || modes) 280f else if (inline) needed else 144f).coerceAtMost(safeWidth)
            val x = if (origin.x > width / 2f) origin.x - w * density else origin.x + 42f * density
            val h = (if (edit) 388f else if (inline) 60f else 240f).coerceAtMost((bottom - top) / density + 48f)
            Column(Modifier.offset { IntOffset(x.coerceIn(left, (end + (40f - w) * density).coerceAtLeast(left)).roundToInt(),
                (origin.y - (if (inline) 6 else 72) * density).coerceIn(top, (bottom + (48f - h) * density).coerceAtLeast(top)).roundToInt()) }
                .width(w.dp).heightIn(max = h.dp).desktopPanelEntrance().desktopMenuGlass(OpalShapes.card, 12.dp, true)
                .verticalScroll(rememberScrollState()).padding(6.dp)) {
                if (modes) SessionWorkspaceModePicker(ui.workMode, canSwitch) { close(); ui.selectSessionMode(it) }
                else if (inline) {
                    Row {
                        for (action in actions) {
                            val enabled = canSwitch || action !in listOf(CapsuleAction.PREVIOUS, CapsuleAction.CYCLE)
                            Box(Modifier.size(48.dp).semantics { contentDescription = if (zh) action.cn else action.en }
                                .desktopMotionClick(enabled) { run(action) }, contentAlignment = Alignment.Center) {
                                OpalGlyphIcon(action.glyph, if (enabled) OpalPalette.TextPrimary else OpalPalette.TextSecondary, 18.dp)
                            }
                        }
                        Box(Modifier.size(48.dp).desktopMotionClick { edit = true }, contentAlignment = Alignment.Center) {
                            OpalText(if (zh) "编辑" else "Edit", fontSize = 12.sp)
                        }
                    }
                } else {
                    if (edit) OpalText(if (zh) "常用操作 · 最多四项" else "Up to four actions", Modifier.padding(8.dp))
                    for (action in if (edit) CapsuleAction.entries else actions) {
                        val selected = action in actions
                        val available = if (edit) (if (selected) actions.size > 1 else actions.size < 4)
                            else action !in listOf(CapsuleAction.PREVIOUS, CapsuleAction.CYCLE) || canSwitch
                        val color = if (!available) OpalPalette.TextSecondary else if (edit && selected)
                            OpalPalette.AccentBlue else OpalPalette.TextPrimary
                        Row(Modifier.fillMaxWidth().desktopMotionClick(available) {
                            if (edit) {
                                actions = if (selected) actions - action else actions + action
                                prefs.edit().putString("actions", actions.joinToString(",") { it.name }).apply()
                            } else run(action)
                        }.heightIn(min = 44.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OpalGlyphIcon(action.glyph, color, 17.dp)
                            OpalText((if (zh) action.cn else action.en) + if (edit && selected) " ✓" else "",
                                Modifier.padding(start = 8.dp), fontSize = 12.sp, color = color)
                        }
                    }
                    if (edit) {
                        OpalSwitchRow(if (zh) "横向展开" else "Horizontal", if (zh) "空间不足时改为竖排" else "Vertical on narrow screens",
                            horizontal, { horizontal = it; prefs.edit().putBoolean("horizontal", it).apply() })
                        if (CapsuleAction.CYCLE in actions) {
                            OpalText(if (zh) "轮换顺序 · 至少两项" else "Cycle order · at least two", fontSize = 12.sp)
                            for (entry in HostWorkspaceEntry.entries) {
                                val mode = WorkspaceMode.valueOf(entry.mode.name)
                                val index = rotation.indexOf(mode)
                                OpalText((if (index >= 0) "${index + 1}  " else "＋  ") + packStringResource(entry.shortTitle),
                                    Modifier.fillMaxWidth().desktopMotionClick(index < 0 || rotation.size > 2) {
                                        rotation = if (index < 0) rotation + mode else rotation - mode
                                        prefs.edit().putString("rotation", rotation.joinToString(",") { it.name }).apply()
                                    }.padding(10.dp), color = if (index < 0) OpalPalette.TextSecondary else OpalPalette.AccentBlue)
                            }
                        }
                    }
                    OpalText(if (edit) (if (zh) "完成" else "Done") else (if (zh) "编辑" else "Edit"),
                        Modifier.fillMaxWidth().desktopMotionClick { edit = !edit }.padding(10.dp),
                        fontSize = 12.sp, color = OpalPalette.AccentBlue)
                }
            }
        }
        if (!edit && !modes) Box(Modifier.offset {
            val p = drag ?: origin
            IntOffset(p.x.roundToInt(), p.y.roundToInt())
        }.size(40.dp, 48.dp).desktopMenuGlass(OpalShapes.capsule, 6.dp, true)
            .semantics {
                contentDescription = if (zh) "快捷胶囊" else "Quick capsule"
                onClick { open = !open; true }
                onLongClick { edit = true; true }
            }.pointerInput(Unit) {
                detectTapGestures(onTap = { open = !open }, onLongPress = { edit = true })
            }.pointerInput(origin, width, height) {
                detectDragGestures(onDragStart = { close(); drag = origin }, onDragCancel = { drag = null },
                    onDragEnd = {
                        drag?.let {
                            right = it.x + 20 * density >= width * .5f
                            fraction = ((it.y - top) / (bottom - top).coerceAtLeast(1f)).coerceIn(0f, 1f)
                            prefs.edit().putBoolean("right", right).putFloat("y", fraction).apply()
                        }
                        drag = null
                    }) { change, delta ->
                    change.consume()
                    val next = (drag ?: origin) + delta
                    drag = Offset(next.x.coerceIn(left, end), next.y.coerceIn(top, bottom))
                }
            }, contentAlignment = Alignment.Center) {
            OpalGlyphIcon(if (open) ChromeGlyph.CLOSE else ChromeGlyph.APPS_GRID, OpalPalette.AccentBlue, 18.dp)
        }
    }
}

internal fun capsuleModes(raw: String?): List<WorkspaceMode> =
    raw.orEmpty().split(',').mapNotNull { name -> WorkspaceMode.entries.find { it.name == name } }
        .distinct().takeIf { it.size >= 2 } ?: WorkspaceMode.entries.toList()

internal fun nextCapsuleMode(order: List<WorkspaceMode>, current: WorkspaceMode) =
    order[(order.indexOf(current) + 1) % order.size]
