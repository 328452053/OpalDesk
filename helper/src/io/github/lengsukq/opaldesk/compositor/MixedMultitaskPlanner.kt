package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.prefs.MultitaskRailEdge
import io.github.lengsukq.opaldesk.protocol.WindowRect
import kotlin.math.roundToInt

/** All mixed-layout cells are interactive mains. Extra tasks remain reachable through
 * the toolbar; a preview strip is only allocated where it leaves every main usable. */
internal object MixedMultitaskPlanner {
    private const val PORTRAIT_MIN_DP = 136f
    private const val LANDSCAPE_MIN_HEIGHT_DP = 116f
    private const val PREVIEW_DP = 64f

    private fun portraitWidth(width: Int, height: Int, density: Float, columns: Int): Int? {
        if (columns !in 2..3 || width <= 0 || height <= 0 || !density.isFinite() || density <= 0f) return null
        val minWidth = maxOf(MultitaskGridPlanner.MAIN_MIN_PX, (PORTRAIT_MIN_DP * density).roundToInt())
        val minHeight = maxOf(MultitaskGridPlanner.MAIN_MIN_PX, (LANDSCAPE_MIN_HEIGHT_DP * density).roundToInt())
        if (height / 2 < minHeight) return null
        val minimum = columns * minWidth
        // The narrow side stays narrow. Portrait cells must be taller than wide and
        // landscape cells wider than each of the two rows, even on unusual aspect ratios.
        val maximum = minOf((width * 3f / 7f).roundToInt(), columns * (height - 1), width - (height + 1) / 2 - 1)
        if (minimum > maximum) return null
        val ideal = (width * (if (columns == 2) .4f else 3f / 7f)).roundToInt()
        return ideal.coerceIn(minimum, maximum)
    }

    fun fits(width: Int, height: Int, density: Float, preset: MultitaskPreset, capacity: Int): Boolean =
        preset.isMixed && capacity >= preset.portraitColumns + 2 &&
            portraitWidth(width, height, density, preset.portraitColumns) != null

    fun plan(bar: WindowRect, body: WindowRect, density: Float, order: List<Int>, requestedPage: Int,
        focused: Int?, preset: MultitaskPreset, mixedOrder: MixedCellOrder? = null): MultitaskLayout {
        val columns = preset.portraitColumns
        val capacity = columns + 2
        val extras = (order.size - capacity).coerceAtLeast(0)
        val previewHeight = (PREVIEW_DP * density).roundToInt().coerceAtLeast(1)
        val previewBody = body.copy(bottom = body.bottom - previewHeight)
        val railCapacity = if (extras > 0 && portraitWidth(previewBody.width, previewBody.height, density, columns) != null)
            (body.width / previewHeight).coerceAtMost(6) else 0
        val area = if (railCapacity > 0) previewBody else body
        val narrow = requireNotNull(portraitWidth(area.width, area.height, density, columns))
        val portrait = if (preset.mixedPortraitRight) area.copy(left = area.right - narrow) else area.copy(right = area.left + narrow)
        val landscape = if (preset.mixedPortraitRight) area.copy(right = portrait.left) else area.copy(left = portrait.right)
        val cells = List(columns) { i ->
            val start = portrait.width * i / columns
            val end = portrait.width * (i + 1) / columns
            if (preset.mixedPortraitRight) portrait.copy(left = portrait.right - end, right = portrait.right - start)
            else portrait.copy(left = portrait.left + start, right = portrait.left + end)
        } + List(2) { i ->
            landscape.copy(top = landscape.top + landscape.height * i / 2,
                bottom = landscape.top + landscape.height * (i + 1) / 2)
        }
        val orderedCells = mixedOrder?.takeIf { it.preset == preset && it.indexes.size == capacity &&
            it.indexes.toSet() == cells.indices.toSet() }?.indexes?.map(cells::get) ?: cells
        val slots = linkedMapOf<Int, WindowRect>()
        val mains = order.take(capacity)
        mains.forEachIndexed { index, id -> slots[id] = orderedCells[index] }
        val pages = if (railCapacity > 0) 1 + (extras - 1) / railCapacity else 1
        val page = requestedPage.coerceIn(0, pages - 1)
        if (railCapacity > 0) {
            val previewIds = order.drop(capacity + page * railCapacity).take(railCapacity)
            previewIds.forEachIndexed { i, id ->
                slots[id] = WindowRect(body.left + body.width * i / previewIds.size, area.bottom,
                    body.left + body.width * (i + 1) / previewIds.size, body.bottom)
            }
        }
        return MultitaskLayout(bar, slots.values.firstOrNull() ?: area, slots, order, page, pages,
            horizontalRail = true, preset = preset, newAppRail = orderedCells.getOrNull(mains.size).takeIf { mains.isNotEmpty() },
            focusedMainId = focused, mainCapacity = capacity, railCapacity = railCapacity,
            canvasBottom = body.bottom, railEdge = MultitaskRailEdge.BOTTOM,
            emptyMains = if (mains.isEmpty()) emptyList() else orderedCells.drop(mains.size), mainCells = cells,
            nativeReference = nativeOrientedMultitaskSlot(cells.first(), area),
            nativeSlotFrames = mains.associateWith { nativeOrientedMultitaskSlot(slots.getValue(it), area) })
    }
}
