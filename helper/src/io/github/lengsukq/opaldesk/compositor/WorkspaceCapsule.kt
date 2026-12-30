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
    MODES("工作模式", "Modes", ChromeGlyph.STAGE_MANAGER);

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
    val canSwitch = ui.canSelectSessionMode(connected) && !ui.memory.switching
    val left = (insets.left + 4f) * density
    val end = (width - (insets.right + 44f) * density).coerceAtLeast(left)
    val top = (maxOf(ui.windowTopInsetDp, insets.top) + 4f) * density
    val bottom = (height - (insets.bottom + 52f) * density).coerceAtLeast(top)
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
        }
    }
    Box(Modifier.fillMaxSize().zIndex(10_016f)) {
        if (open || edit || modes) {
            Box(Modifier.fillMaxSize().padding(bottom = 92.dp).pointerInput(Unit) { detectTapGestures { close() } })
            val w = if (edit || modes) 280f else 144f
            val x = if (origin.x > width / 2f) origin.x - w * density else origin.x + 42f * density
            val h = if (edit) 388f else 240f
            Column(Modifier.offset { IntOffset(x.coerceIn(0f, (width - w * density).coerceAtLeast(0f)).roundToInt(),
                (origin.y - 72 * density).coerceIn(0f, (height - h * density).coerceAtLeast(0f)).roundToInt()) }
                .width(w.dp).heightIn(max = h.dp).desktopPanelEntrance().desktopMenuGlass(OpalShapes.card, 12.dp, true)
                .verticalScroll(rememberScrollState()).padding(6.dp)) {
                if (modes) SessionWorkspaceModePicker(ui.workMode, canSwitch) { close(); ui.selectSessionMode(it) }
                else {
                    if (edit) OpalText(if (zh) "常用操作 · 最多四项" else "Up to four actions", Modifier.padding(8.dp))
                    for (action in if (edit) CapsuleAction.entries else actions) {
                        val selected = action in actions
                        val available = if (edit) (if (selected) actions.size > 1 else actions.size < 4)
                            else action != CapsuleAction.PREVIOUS || canSwitch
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
