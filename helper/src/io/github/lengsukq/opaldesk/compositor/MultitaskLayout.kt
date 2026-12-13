package io.github.lengsukq.opaldesk.compositor

import androidx.compose.ui.geometry.Offset
import io.github.lengsukq.opaldesk.protocol.CompositorScene
import io.github.lengsukq.opaldesk.protocol.WindowRect
import kotlin.math.roundToInt

/** Positions in the root canvas, in pixels. Both composition and hit testing use this exact plan. */
internal data class MultitaskLayout(
    val toolbar: WindowRect,
    val main: WindowRect,
    val slots: Map<Int, WindowRect>,
    val order: List<Int>,
    val page: Int,
    val pages: Int,
    val horizontalRail: Boolean,
) {
    val primary: Int? get() = order.firstOrNull()

    /** Re-enter from the rail edge, never by flying across from a hidden DeX frame. */
    fun parkedOrigin(): WindowRect {
        val sample = slots.entries.firstOrNull { it.key != primary }?.value ?: toolbar
        return if (horizontalRail || slots.size <= 1) sample.copy(top = -sample.height, bottom = 0)
        else sample.copy(left = -sample.width, right = 0)
    }

    fun dropTarget(source: Int, point: Offset): Int? {
        if (source !in slots || !point.x.isFinite() || !point.y.isFinite()) return null
        return slots.entries.firstOrNull { (id, r) ->
            id != source && point.x >= r.left && point.x < r.right && point.y >= r.top && point.y < r.bottom
        }?.key
    }

    fun drop(source: Int, point: Offset): MultitaskDrop? {
        val target = dropTarget(source, point) ?: return null
        // The daemon owns focus. Do not move either card until focus has actually changed.
        if (source == primary || target == primary) return MultitaskDrop.Activate(if (target == primary) source else target)
        val updated = order.toMutableList()
        val destination = updated.indexOf(target)
        updated.remove(source)
        updated.add(destination, source)
        return MultitaskDrop.Reorder(updated)
    }
}

internal sealed interface MultitaskDrop {
    data class Activate(val id: Int) : MultitaskDrop
    data class Reorder(val order: List<Int>) : MultitaskDrop
}

internal object MultitaskLayoutPolicy {
    /** Preserve explicit ordering even when z-order changes; swap only the incoming and outgoing tasks. */
    fun reconcile(previous: List<Int>, scene: CompositorScene): List<Int> {
        val visible = scene.visibleWindows.asReversed().map { it.windowId }
        val focus = scene.focusedWindow?.windowId ?: return emptyList()
        val kept = previous.distinct().filterTo(mutableListOf()) { it in visible }
        val at = kept.indexOf(focus)
        if (at < 0) kept.add(0, focus)
        else if (at > 0) {
            kept[at] = kept[0]
            kept[0] = focus
        }
        return kept + visible.filterNot { it in kept }
    }

    fun plan(
        canvasW: Int, canvasH: Int, density: Float, topInsetDp: Float,
        order: List<Int>, requestedPage: Int,
    ): MultitaskLayout? {
        if (canvasW < 4 || canvasH < 8 || !density.isFinite() || density <= 0f || !topInsetDp.isFinite()) return null
        fun px(dp: Float) = (dp * density).roundToInt().coerceAtLeast(1)
        val top = (topInsetDp * density).roundToInt().coerceAtLeast(0)
        val w = canvasW / density
        val gap = minOf(px(if (w >= 600) 10f else 6f), canvasW / 4, (canvasH - top) / 5)
        if (gap < 1) return null
        val barHeight = minOf(px(if (canvasH / density < 290f) 42f else 50f), (canvasH - top - 3 * gap) / 2)
        if (barHeight < 1) return null
        val bar = WindowRect(gap, top + gap, canvasW - gap, top + gap + barHeight)
        val body = WindowRect(gap, bar.bottom + gap, bar.right, canvasH - gap)
        // A narrow phone cannot carry a left rail without crushing the primary app. Prefer a strip,
        // then fall back to the app switcher in the bar for split-screen/micro displays.
        val horizontal = body.width < px(350f) && body.height >= px(300f)
        val length = if (horizontal) body.width else body.height
        val capacity = when {
            order.size <= 1 -> 0
            horizontal -> ((length + gap) / (px(80f) + gap)).coerceAtMost(3)
            body.width < px(350f) || body.height < px(92f) -> 0
            else -> ((length + gap) / (px(94f) + gap)).coerceAtMost(3)
        }
        if (capacity == 0) {
            return MultitaskLayout(bar, body, order.firstOrNull()?.let { mapOf(it to body) }.orEmpty(), order, 0, 1, false)
        }
        val pages = (order.size - 2) / capacity + 1
        val page = requestedPage.coerceIn(0, pages - 1)
        val railIds = order.drop(1 + page * capacity).take(capacity)
        val breadth = if (horizontal) minOf(px(116f), body.height / 4)
            else (body.width * (if (canvasW > canvasH) .213f else .25f)).roundToInt().coerceIn(px(84f), px(300f))
        val main = if (horizontal) body.copy(top = body.top + breadth + gap)
            else body.copy(left = body.left + breadth + gap)
        val slots = linkedMapOf(order.first() to main)
        // Limit sparse rails to a comfortable aspect, rather than stretching a lone preview.
        val count = railIds.size
        val available = length - (count - 1) * gap
        val size = minOf(available / count, (breadth * if (horizontal) 1.6f else 2.25f).roundToInt())
        val start = (length - (count * size + (count - 1) * gap)) / 2
        railIds.forEachIndexed { i, id ->
            val offset = start + i * (size + gap)
            slots[id] = if (horizontal)
                WindowRect(body.left + offset, body.top, body.left + offset + size, body.top + breadth)
            else WindowRect(body.left, body.top + offset, body.left + breadth, body.top + offset + size)
        }
        return MultitaskLayout(bar, main, slots, order, page, pages, horizontal)
    }
}
