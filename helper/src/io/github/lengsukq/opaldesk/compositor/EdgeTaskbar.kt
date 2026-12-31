package io.github.lengsukq.opaldesk.compositor

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.lengsukq.opaldesk.bar.BarComponentId
import io.github.lengsukq.opaldesk.bar.DockLayoutEntry
import io.github.lengsukq.opaldesk.prefs.TaskbarAlignment
import io.github.lengsukq.opaldesk.prefs.TaskbarLayout

/** Preserve tool order within each side. Explicit app pins always join running apps. */
internal fun taskbarGroups(
    regions: List<List<DockLayoutEntry>>, layout: TaskbarLayout = TaskbarLayout(),
): List<List<DockLayoutEntry>> {
    val left = mutableListOf<DockLayoutEntry>()
    val apps = mutableListOf<DockLayoutEntry>()
    val right = mutableListOf<DockLayoutEntry>()
    regions.forEachIndexed { index, region ->
        for (entry in region) when {
            entry.appKey != null -> apps.add(entry)
            entry.component == BarComponentId.WIDGETS ->
                if (layout.widgetsOnLeft(index)) left.add(entry) else right.add(entry)
            index == 0 || index == 1 && entry.component in listOf(BarComponentId.APPS, BarComponentId.SEARCH) ->
                left.add(entry)
            else -> right.add(entry)
        }
    }
    return listOf(left, apps, right)
}

/** Budget full tiles for tools. The widget stack has its own non-scrolling footprint. */
internal fun taskbarWidths(
    width: Float, tile: Float, start: Float, apps: Float, end: Float,
    alignment: TaskbarAlignment = TaskbarAlignment.CENTER, leftFixed: Float = 0f, rightFixed: Float = 0f,
): List<Float> {
    if (tile <= 0f || width < 3 * tile + leftFixed + rightFixed) return emptyList()
    val minimum = tile + maxOf(leftFixed, rightFixed)
    val center = apps.coerceIn(tile, maxOf(tile, minOf(width - 2 * minimum, width * .45f)))
    val limit = (width - center) / 2
    fun budget(desired: Float, fixed: Float): Float {
        if (desired <= limit) return desired
        return fixed + ((limit - fixed) / tile).toInt().coerceAtLeast(1) * tile
    }
    var left = budget(start, leftFixed)
    var right = budget(end, rightFixed)
    if (minimum > limit) {
        // A wide stack on a phone may leave space for only one app and a tool on either side.
        left = leftFixed + tile
        right = rightFixed + tile
    } else if (alignment == TaskbarAlignment.CENTER) {
        left = maxOf(left, right)
        right = left
    }
    return listOf(left, width - left - right, right)
}

internal val TaskbarAlignment.arrangement: Alignment.Horizontal
    get() = when (this) {
        TaskbarAlignment.LEFT -> Alignment.Start
        TaskbarAlignment.CENTER -> Alignment.CenterHorizontally
        TaskbarAlignment.RIGHT -> Alignment.End
    }

@Composable
internal fun EdgeTaskbar(
    regions: List<List<DockLayoutEntry>>, layout: TaskbarLayout, tray: DesktopTrayState?, size: Dp, spacing: Dp,
    modifier: Modifier, render: @Composable (DockLayoutEntry, Modifier) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val groups = taskbarGroups(regions, layout)
        val tile = (size + spacing).value
        val widgets = groups.map { group -> group.firstOrNull { it.component == BarComponentId.WIDGETS } }
        val widgetWidths = widgets.map { widget -> widget?.let { it.preferredDp + spacing.value } ?: 0f }
        val desired = groups.map { group -> group.sumOf { (it.preferredDp + spacing.value).toDouble() }.toFloat() }
        val pinned = tray?.items?.values?.count { it == TrayPlace.DOCK } ?: 0
        val trayWidth = if (tray == null) 0f else tile
        val widths = taskbarWidths(maxWidth.value, tile, desired[0], desired[1], desired[2] + trayWidth * (1 + pinned),
            layout.apps, widgetWidths[0], widgetWidths[2] + trayWidth)
        val traySlots = minOf(pinned, trayCapacity(widths.lastOrNull() ?: 0f, trayWidth + desired[2], tile))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (widths.isEmpty()) {
                LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(spacing),
                    verticalAlignment = Alignment.CenterVertically) {
                    items(groups.flatten(), key = { it.key }) { render(it, Modifier.animateItem()) }
                }
                if (tray != null) TrayButtons(tray, size, 0)
            } else {
                groups.forEachIndexed { index, group ->
                    val alignment = when (index) {
                        0 -> Alignment.Start
                        1 -> layout.apps.arrangement
                        else -> Alignment.End
                    }
                    val fixed = widgetWidths[index] + if (index == 2) trayWidth * (1 + traySlots) else 0f
                    val entries = group.filterNot { it.component == BarComponentId.WIDGETS }
                    val content = entries.size * tile
                    val available = widths[index] - fixed
                    val strip = if (content <= available) content else (available / tile).toInt().coerceAtLeast(1) * tile
                    Row(Modifier.width(widths[index].dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.aligned(alignment)) {
                        if (index == 2) widgets[index]?.let { render(it, Modifier.padding(horizontal = spacing / 2)) }
                        if (entries.isNotEmpty()) LazyRow(Modifier.width(strip.dp),
                            horizontalArrangement = Arrangement.spacedBy(spacing, alignment),
                            verticalAlignment = Alignment.CenterVertically, contentPadding = PaddingValues(horizontal = spacing / 2)) {
                            items(entries, key = { it.key }) { render(it, Modifier.animateItem()) }
                        }
                        if (index == 0) widgets[index]?.let { render(it, Modifier.padding(horizontal = spacing / 2)) }
                        if (index == 2 && tray != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(spacing)) { TrayButtons(tray, size, traySlots) }
                        }
                    }
                }
            }
        }
    }
}
