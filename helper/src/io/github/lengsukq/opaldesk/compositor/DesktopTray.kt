package io.github.lengsukq.opaldesk.compositor

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.BatteryManager
import android.provider.Settings
import android.view.KeyEvent
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.DesktopSessionCoordinator
import io.github.lengsukq.opaldesk.prefs.DockPosition
import io.github.lengsukq.opaldesk.input.WindowPresetSizing
import io.github.lengsukq.opaldesk.protocol.CompositorScene
import io.github.lengsukq.opaldesk.protocol.WindowTilingLayout
import io.github.lengsukq.opaldesk.refreshFittedSurfaceSync
import io.github.lengsukq.opaldesk.search.DesktopCommandSpec
import io.github.lengsukq.opaldesk.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class TrayItem(val cn: String, val en: String) {
    BLUETOOTH("蓝牙", "Bluetooth"), VOLUME("媒体音量", "Volume"), POWER("电池电流", "Battery current"),
    RAM("可用内存", "Free RAM"), SHOT("桌面截图", "Screenshot")
}

internal enum class TrayPlace { DOCK, MENU, HIDDEN }

internal class DesktopTrayState(context: Context, val ui: WorkspaceUiState) {
    private val prefs = context.getSharedPreferences("desktop_tray", 0)
    val items = mutableStateMapOf<TrayItem, TrayPlace>().apply {
        TrayItem.entries.forEach { item ->
            this[item] = TrayPlace.entries.find { it.name == prefs.getString(item.name, null) } ?: TrayPlace.MENU
        }
    }
    var selected by mutableStateOf<TrayItem?>(null)
    fun show(item: TrayItem? = null) {
        ui.dismissAllPopovers()
        selected = item
        ui.showTray = true
    }
    fun move(item: TrayItem, place: TrayPlace) {
        items[item] = place
        prefs.edit().putString(item.name, place.name).apply()
    }
}

internal val LocalDesktopTray = staticCompositionLocalOf<DesktopTrayState?> { null }

internal fun Modifier.trayContext(tray: DesktopTrayState?): Modifier {
    if (tray == null) return this
    return onKeyEvent {
        val e = it.nativeKeyEvent
        if (e.keyCode != KeyEvent.KEYCODE_MENU && !(e.keyCode == KeyEvent.KEYCODE_F10 && e.isShiftPressed)) false
        else {
            if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) tray.show()
            true
        }
    }.pointerInput(tray) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (!down.isConsumed && currentEvent.buttons.isSecondaryPressed) {
                down.consume()
                tray.show()
            }
        }
    }.pointerInput(tray) { detectTapGestures(onLongPress = { tray.show() }) }
}

internal fun trayCapacity(available: Float, occupied: Float, tile: Float): Int =
    if (tile <= 0f) 0 else ((available - occupied) / tile).toInt().coerceIn(0, TrayItem.entries.size)

@Composable
internal fun TrayButtons(tray: DesktopTrayState, size: Dp, capacity: Int) {
    val zh = LocalConfiguration.current.locales[0].language == "zh"
    val pinned = TrayItem.entries.filter { tray.items[it] == TrayPlace.DOCK }.take(capacity)
    for (item in pinned) {
        val label = if (zh) item.cn else item.en
        Box(Modifier.size(size).semantics { contentDescription = label }.desktopMotionClick { tray.show(item) },
            contentAlignment = Alignment.Center) {
            if (item == TrayItem.SHOT) ScreenshotIcon(size * .5f)
            else OpalText(when (item) {
                TrayItem.BLUETOOTH -> "BT"
                TrayItem.VOLUME -> "♫"
                TrayItem.POWER -> "mA"
                else -> "RAM"
            }, fontSize = 11.sp)
        }
    }
    Box(Modifier.size(size).semantics { contentDescription = if (zh) "桌面托盘" else "Desktop tray" }
        .desktopMotionClick { tray.show() }, contentAlignment = Alignment.Center) {
        OpalGlyphIcon(ChromeGlyph.CHEVRON_UP, size = size * .48f)
    }
}

@Composable
private fun ScreenshotIcon(iconSize: Dp) {
    val color = OpalPalette.TextPrimary
    Canvas(Modifier.size(iconSize)) {
        val unit = size.minDimension / 12
        val corner = Offset(unit, unit)
        repeat(4) { quadrant ->
            rotate(quadrant * 90f) {
                drawLine(color, corner, Offset(unit * 4, unit), unit, StrokeCap.Round)
                drawLine(color, corner, Offset(unit, unit * 4), unit, StrokeCap.Round)
            }
        }
        drawCircle(color, unit * 1.5f)
    }
}

@Composable
internal fun DesktopTrayPanel(tray: DesktopTrayState, scene: CompositorScene, position: DockPosition) {
    val ui = tray.ui
    val ctx = LocalContext.current
    val density = LocalDensity.current.density
    val grant = LocalDesktopRenderGrant.current
    val scope = rememberCoroutineScope()
    DisposableEffect(ui) { onDispose { ui.showTray = false } }
    if (!ui.showTray) return
    val zh = LocalConfiguration.current.locales[0].language == "zh"
    fun text(cn: String, en: String) = if (zh) cn else en
    var editing by remember { mutableStateOf(false) }
    val captureWindow = LocalDesktopCaptureWindow.current ?: ControlCenterActions.findActivity(ctx)?.window
    val afterExit = rememberAfterOverlayExit { ui.showTray }
    val anchor = when (position) {
        DockPosition.TOP -> Alignment.TopEnd
        DockPosition.LEFT -> Alignment.BottomStart
        else -> Alignment.BottomEnd
    }
    val inset = ui.windowDockInsets
    Box(Modifier.fillMaxSize().zIndex(10_029f).pointerInput(Unit) { detectTapGestures { ui.showTray = false } }
        .padding((inset.left + 8).dp, (maxOf(ui.windowTopInsetDp, inset.top) + 8).dp,
            (inset.right + 8).dp, (inset.bottom + 8).dp), contentAlignment = anchor) {
        Column(Modifier.widthIn(max = 318.dp).fillMaxWidth().desktopMenuGlass(OpalShapes.card, 8.dp, true)
            .verticalScroll(rememberScrollState()).padding(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                BrowseButton(text("桌面托盘", "Desktop tray")) { tray.selected = null; editing = false }
                BrowseButton(if (editing) text("完成", "Done") else text("编辑", "Edit")) { editing = !editing }
                BrowseButton("×") { ui.showTray = false }
            }
            if (!editing && tray.selected == null) {
                Row {
                    BrowseButton(text("平铺", "Tile")) { ui.toggleTilingPopover(PopoverAnchorSource.DOCK) }
                    BrowseButton(text("层叠", "Cascade")) {
                        ui.showTray = false
                        if (grant != null && DesktopSessionCoordinator.isCurrent(grant))
                            applyWindowTilingLayout(WindowTilingLayout.CASCADE, scene, scene.canvasWidth, scene.canvasHeight, density, workspace = ui)
                    }
                    BrowseButton(text("显示桌面", "Show desktop")) {
                        ui.showTray = false
                        if (grant != null && DesktopSessionCoordinator.isCurrent(grant)) WorkspaceWindowActions.minimizeAll(scene, ui)
                    }
                }
                BrowseButton(text("刷新可见窗口画面", "Refresh visible surfaces")) {
                    ui.showTray = false
                    val windows = scene.visibleWindows.filter { it.isLive && it.taskVerified && !it.renderResolutionPinned && !it.isFullscreen }
                    scope.launch {
                        val count = withContext(Dispatchers.IO) {
                            windows.count { w -> grant != null && DesktopSessionCoordinator.isCurrent(grant) &&
                                BridgeClient.refreshFittedSurfaceSync(grant, w, WindowPresetSizing.OWNED_FLOATING) }
                        }
                        Toast.makeText(ctx, text("已刷新 $count 个窗口", "Refreshed $count windows"), Toast.LENGTH_SHORT).show()
                    }
                }
            }
            for (item in TrayItem.entries) {
                val name = text(item.cn, item.en)
                if (editing) {
                    val place = tray.items.getValue(item)
                    OpalText(name, fontSize = 12.sp)
                    OpalSegmentedRow(if (zh) listOf("常驻", "托盘", "隐藏") else listOf("Dock", "Tray", "Hide"),
                        place.ordinal, onSelect = { tray.move(item, TrayPlace.entries[it]) })
                } else if (tray.items[item] != TrayPlace.HIDDEN && (tray.selected == null || tray.selected == item)) {
                    TrayControl(item, name, zh) {
                        runDesktopScreenshot(DesktopCommandSpec.DESKTOP, ctx, captureWindow, 0, afterExit) { ui.showTray = false }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrayControl(item: TrayItem, name: String, zh: Boolean, screenshot: () -> Unit) {
    val context = LocalContext.current
    when (item) {
        TrayItem.BLUETOOTH -> BrowseButton("$name  ↗") {
            runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure { Toast.makeText(context, if (zh) "无法打开蓝牙设置" else "Bluetooth settings unavailable", Toast.LENGTH_SHORT).show() }
        }
        TrayItem.SHOT -> BrowseButton(name, screenshot)
        TrayItem.VOLUME -> {
            val audio = context.getSystemService(AudioManager::class.java) ?: return
            val stream = AudioManager.STREAM_MUSIC
            var level by remember { mutableIntStateOf(audio.getStreamVolume(stream)) }
            val max = audio.getStreamMaxVolume(stream).coerceAtLeast(1)
            fun set(value: Int) {
                runCatching { audio.setStreamVolume(stream, value, 0) }.onFailure {
                    Toast.makeText(context, if (zh) "音量调整受限" else "Volume adjustment blocked", Toast.LENGTH_SHORT).show()
                }
                level = audio.getStreamVolume(stream)
            }
            var previous by remember { mutableIntStateOf(max / 2 + 1) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                BrowseButton(if (level == 0) (if (zh) "恢复" else "Unmute") else (if (zh) "静音" else "Mute")) {
                    if (level > 0) { previous = level; set(0) } else set(previous)
                }
                OpalGlassSlider(level.toFloat(), 0f..max.toFloat(), { set(it.toInt()) }, Modifier.weight(1f))
                OpalText(" ${100 * level / max}%", fontSize = 12.sp)
            }
        }
        TrayItem.POWER, TrayItem.RAM -> {
            var value by remember(item) { mutableStateOf("—") }
            LaunchedEffect(item) {
                while (true) {
                    value = withContext(Dispatchers.IO) {
                        if (item == TrayItem.RAM) {
                            val memory = ActivityManager.MemoryInfo()
                            context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(memory)
                            "${memory.availMem / 1048576} MiB"
                        } else context.getSystemService(BatteryManager::class.java)
                            ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)?.takeUnless { it == Int.MIN_VALUE }
                            ?.let { "${it / 1000} mA" } ?: "—"
                    }
                    delay(2000)
                }
            }
            OpalText("$name  $value", Modifier.padding(10.dp), fontSize = 13.sp)
        }
    }
}
