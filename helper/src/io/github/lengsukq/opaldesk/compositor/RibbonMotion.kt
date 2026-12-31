package io.github.lengsukq.opaldesk.compositor

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.*
import io.github.lengsukq.opaldesk.protocol.WindowRect
import kotlin.math.abs
import android.view.MotionEvent

internal fun ribbonSlots(ids: List<Int>, area: WindowRect, focus: Int, widths: Map<Int, Int>, vertical: Boolean): Map<Int, WindowRect> {
    val extent = if (vertical) area.height else area.width
    val spans = ids.map { (extent * (widths[it] ?: 82).coerceIn(35, 94) / 100).coerceAtLeast(1) }
    val index = ids.indexOf(focus)
    if (index < 0) return emptyMap()
    var cursor = (extent - spans[index]) / 2 - spans.take(index).sum()
    return ids.mapIndexed { i, id ->
        val start = cursor
        cursor += spans[i]
        id to if (vertical) area.copy(top = area.top + start, bottom = area.top + cursor)
            else area.copy(left = area.left + start, right = area.left + cursor)
    }.toMap()
}

internal fun ribbonSnap(slots: Map<Int, WindowRect>, focus: Int, vertical: Boolean,
    drag: Float, velocity: Float, extent: Float): Int {
    fun center(r: WindowRect) = if (vertical) (r.top + r.bottom) * .5f else (r.left + r.right) * .5f
    val point = center(slots[focus] ?: return focus) - drag - (velocity * .16f).coerceIn(-extent * .48f, extent * .48f)
    return slots.minByOrNull { abs(center(it.value) - point) }?.key ?: focus
}

internal class RibbonMotion {
    var delta by mutableFloatStateOf(0f)
    var moving by mutableStateOf(false)
    var release by mutableStateOf<Float?>(null)
    var range = -Float.MAX_VALUE..Float.MAX_VALUE
    fun cancel() {
        delta = 0f
        moving = false
        release = null
    }
}

internal fun Modifier.ribbonShift(browse: PaneBrowse?): Modifier {
    if (browse == null || !browse.ribbon) return this
    return graphicsLayer {
        if (browse.vertical) translationY = browse.motion.delta else translationX = browse.motion.delta
    }
}

@Composable
internal fun RibbonSettle(browse: PaneBrowse, layout: MultitaskLayout, select: (Int) -> Unit) {
    val motion = browse.motion
    val animated = io.github.lengsukq.opaldesk.ui.LocalDesktopChromeAppearance.current.speed > 0
    val focus = layout.primary ?: return
    val extent = if (browse.vertical) layout.canvasBottom - layout.toolbar.bottom else layout.toolbar.width
    val callback by rememberUpdatedState(select)
    DisposableEffect(motion, layout) {
        val centers = layout.slots.values.map { if (browse.vertical) (it.top + it.bottom) / 2f else (it.left + it.right) / 2f }
        val center = if (browse.vertical) (layout.canvasBottom + layout.toolbar.bottom) / 2f else layout.toolbar.width / 2f
        val slack = extent * .08f
        motion.range = (center - centers.max() - slack)..(center - centers.min() + slack)
        onDispose { motion.cancel() }
    }
    val velocity = motion.release ?: return
    LaunchedEffect(velocity, layout) {
        val target = ribbonSnap(layout.slots, focus, browse.vertical, motion.delta, velocity, extent.toFloat())
        val frame = layout.slots.getValue(target)
        val offset = if (browse.vertical) (layout.canvasBottom + layout.toolbar.bottom - frame.top - frame.bottom) / 2f
            else (layout.toolbar.width - frame.left - frame.right) / 2f
        if (animated) Animatable(motion.delta).animateTo(offset, tween(185)) { motion.delta = value }
        motion.cancel()
        if (target != focus) callback(target)
    }
}

/** Observe on the ancestor, so taking the stream cancels the AndroidView beneath it. */
internal fun Modifier.ribbonGestures(ui: WorkspaceUiState, browse: PaneBrowse?): Modifier {
    if (browse == null || !browse.ribbon || ui.hasAnyOpenOverlay()) return this
    return pointerInput(browse) {
        val motion = browse.motion
        fun axis(point: Offset) = if (browse.vertical) point.y else point.x
        fun cross(point: Offset) = if (browse.vertical) point.x else point.y
        try {
            awaitEachGesture {
                val first = awaitFirstDown(false, PointerEventPass.Initial)
                if (first.type != PointerType.Touch || motion.moving) return@awaitEachGesture
                var origins: Map<PointerId, Offset>? = null
                var previous = 0f
                var time = 0L
                var speed = 0f
                var captured = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val raw = event.motionEvent
                    if (raw == null || raw.actionMasked == MotionEvent.ACTION_CANCEL || raw.flags and MotionEvent.FLAG_CANCELED != 0 ||
                        captured && !motion.moving) {
                        motion.cancel()
                        break
                    }
                    val fingers = event.changes.filter { it.pressed && it.type == PointerType.Touch }
                    if (captured) event.changes.forEach { it.consume() }
                    if (fingers.size > 3 || fingers.size < 3 && origins != null) {
                        if (captured) {
                            if (fingers.size != 2 || raw.actionMasked != MotionEvent.ACTION_POINTER_UP) motion.cancel()
                            else motion.release = if (event.changes.first().uptimeMillis - time > 90) 0f else speed
                            while (currentEvent.changes.any { it.pressed }) {
                                awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                            }
                        }
                        break
                    }
                    if (fingers.isEmpty()) break
                    if (fingers.size < 3) continue
                    val start = origins ?: fingers.associate { it.id to it.position }.also { origins = it }
                    if (fingers.any { it.id !in start }) { motion.cancel(); break }
                    val moves = fingers.map { it.position - start.getValue(it.id) }
                    val distance = moves.sumOf { axis(it).toDouble() }.toFloat() / 3
                    if (!captured) {
                        if (abs(distance) < viewConfiguration.touchSlop) continue
                        if (moves.any { axis(it) * distance <= 0 || abs(cross(it)) > abs(axis(it)) }) break
                        captured = true
                        motion.moving = true
                        event.changes.forEach { it.consume() }
                    }
                    val now = fingers.first().uptimeMillis
                    if (now > time && time > 0) speed = (distance - previous) * 1000f / (now - time)
                    previous = distance
                    time = now
                    motion.delta = distance.coerceIn(motion.range)
                }
            }
        } finally { motion.cancel() }
    }
}
