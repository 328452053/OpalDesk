package io.github.lengsukq.opaldesk.compositor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.prefs.SavedCanvasCrop
import io.github.lengsukq.opaldesk.protocol.CompositorScene
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.protocol.WindowRect
import io.github.lengsukq.opaldesk.ui.*

internal data class FixedArea(val id: Int, val crop: SavedCanvasCrop, val height: Float = .36f, val editing: Boolean = false) {
    fun project(bar: WindowRect, area: WindowRect, main: Int, ids: List<Int>, density: Float): MultitaskLayout? {
        if (id !in ids || id == main || !crop.valid || area.height < 144 * density) return null
        val gap = (32 * density).toInt()
        val fraction = if (editing) .72f else height.coerceIn(.2f, .72f)
        val top = area.copy(bottom = area.top + ((area.height - gap) * fraction).toInt())
        val lower = area.copy(top = top.bottom + gap)
        return MultitaskLayout(bar, lower, mapOf(id to top, main to lower), listOf(main, id) + (ids - main - id),
            0, 1, false, mainCapacity = 2, canvasBottom = area.bottom)
    }
}

internal fun defaultFixedCrop(width: Int, height: Int) =
    SavedCanvasCrop(bottom = (width * 9f / (height.coerceAtLeast(1) * 16f)).coerceIn(CanvasCropGeometry.MIN_EDGE, 1f))

internal fun fixedBrowse(scope: MultitaskSlotScope, layout: MultitaskLayout, scene: CompositorScene,
    window: CompositorWindow): PaneBrowse? {
    val members = layout.order.map { id ->
        val w = scene.visibleWindows.singleOrNull { it.windowId == id } ?: return null
        MultitaskCellIdentity(w)
    }
    val other = members.firstOrNull { it.id != window.windowId } ?: return null
    if (!window.isLive || !window.taskVerified || MultitaskCellIdentity(window) !in members) return null
    return PaneBrowse(scope, members, false, other.id,
        pin = FixedArea(window.windowId, defaultFixedCrop(window.contentWidth, window.contentHeight)))
}

internal val LocalFixedCrop = staticCompositionLocalOf<SavedCanvasCrop?> { null }

private fun SavedCanvasCrop.rect(w: Float, h: Float) = Rect(left * w, top * h, right * w, bottom * h)

private class FixedClip(val crop: SavedCanvasCrop) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
        Outline.Rectangle(crop.rect(size.width, size.height))
}

/** Transform the mounted source, so AndroidView receives inverse-mapped touch coordinates. */
@Composable
internal fun Modifier.fixedSource(frame: WindowRect, w: Int, h: Int): Modifier {
    val crop = LocalFixedCrop.current ?: return this
    val source = crop.rect(w.toFloat(), h.toFloat())
    val zoom = minOf(frame.width / source.width, frame.height / source.height)
    val outline = remember(crop) { FixedClip(crop) }
    return graphicsLayer {
        shape = outline
        clip = true
        scaleX = zoom
        scaleY = zoom
        translationX = (w / 2f - source.center.x) * zoom
        translationY = (h / 2f - source.center.y) * zoom
    }
}

@Composable
internal fun FixedAreaControls(browse: PaneBrowse, layout: MultitaskLayout, scene: CompositorScene, zh: Boolean,
    update: (PaneBrowse, Int?) -> Unit, close: () -> Unit) {
    val pin = browse.pin ?: return
    val top = layout.slots.getValue(pin.id)
    val window = scene.visibleWindows.singleOrNull { it.windowId == pin.id } ?: return
    var draft by remember(pin, window.contentWidth, window.contentHeight) { mutableStateOf(pin.crop) }
    fun change(next: FixedArea) = update(browse.copy(pin = next), null)
    if (pin.editing) {
        val (w, h) = MultitaskLayoutPolicy.contentFit(window.contentWidth, window.contentHeight, top.width, top.height)
        val accent = OpalPalette.AccentBlue
        Box(Modifier.multitaskSlot(top).desktopMotionClick { }, contentAlignment = Alignment.Center) {
            Canvas(with(LocalDensity.current) { Modifier.size(w.toDp(), h.toDp()) }
                .pointerInput(w, h, pin) {
                    var origin = Offset.Zero
                    var before = pin.crop
                    var handle = 0
                    detectDragGestures(onDragStart = {
                        origin = it
                        before = draft
                        handle = CanvasCropGeometry.hit(before, it.x / w, it.y / h, 12.dp.toPx() / w, 12.dp.toPx() / h)
                    }, onDragCancel = { draft = before }) { event, _ ->
                        event.consume()
                        draft = CanvasCropGeometry.drag(before, handle, origin.x / w, origin.y / h,
                            event.position.x / w, event.position.y / h)
                    }
                }) {
                val rect = draft.rect(size.width, size.height)
                drawRect(accent, rect.topLeft, rect.size, style = Stroke(2.dp.toPx()))
            }
        }
    }
    val divider = top.copy(top = top.bottom, bottom = layout.main.top)
    var delta by remember(browse) { mutableFloatStateOf(0f) }
    val height = (layout.canvasBottom - layout.toolbar.bottom - divider.height).coerceAtLeast(1)
    Box(Modifier.multitaskSlot(divider).multitaskBarGlass().pointerInput(browse) {
        if (!pin.editing) detectVerticalDragGestures(onDragStart = { delta = 0f }, onDragCancel = { delta = 0f },
            onDragEnd = { change(pin.copy(height = (pin.height + delta / height).coerceIn(.2f, .72f))); delta = 0f }
        ) { event, dy -> event.consume(); delta += dy }
    }, contentAlignment = Alignment.Center) {
        val percent = ((pin.height + delta / height).coerceIn(.2f, .72f) * 100).toInt()
        OpalText(if (pin.editing) (if (zh) "拖动框选画面" else "Drag to crop")
            else if (zh) "↕  调整高度  $percent%" else "↕  Height  $percent%", fontSize = 12.sp)
    }
    Row(Modifier.multitaskSlot(layout.toolbar).multitaskBarGlass().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically) {
        if (pin.editing) {
            BrowseButton(if (zh) "完成" else "Done") { change(pin.copy(editing = false, crop = draft)) }
            BrowseButton(if (zh) "取消" else "Cancel") { change(pin.copy(editing = false)) }
            BrowseButton(if (zh) "完整画面" else "Full frame") { draft = SavedCanvasCrop() }
        } else {
            BrowseButton(if (zh) "取消固定" else "Unpin", close)
            BrowseButton(if (zh) "框选画面" else "Crop") { change(pin.copy(editing = true)) }
            for (member in browse.members.filter { it.id != pin.id }) {
                val title = scene.visibleWindows.singleOrNull { it.windowId == member.id }?.title ?: continue
                BrowseButton((if (member.id == layout.primary) "✓ " else "") + title) {
                    update(browse.copy(enlarged = member.id), member.id)
                }
            }
        }
    }
}
