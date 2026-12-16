package io.github.lengsukq.opaldesk.compositor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import io.github.lengsukq.opaldesk.ui.packStringResource as stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.prefs.MultitaskGrid
import io.github.lengsukq.opaldesk.ui.*

/** With one or no apps the live map is just a rectangle. Show the selected topology instead.
 * Plan a fully populated custom preset on a large canvas so even 5×2 and 2×5 are legible.
 * These IDs are only keys in a local diagram, never app, task or virtual display requests. */
internal fun multitaskDiagramSample(preset: MultitaskPreset, grid: MultitaskGrid? = null): MultitaskLayout {
    val count = when {
        grid != null -> grid.mainRows * grid.mainColumns + grid.railRows * grid.railColumns
        preset.isGrid4 -> 5
        preset.isGrid6 -> 7
        preset.isTwin -> 12
        else -> 4
    }
    val width = if (grid == null) 1000 else 1800
    val height = if (grid == null) 800 else 1800
    return requireNotNull(MultitaskLayoutPolicy.plan(width, height, 1f, 0f, (1..count).toList(), 0, preset, custom = grid))
}

/** The divider belongs inside a stacked workspace, unlike the top toolbar. */
@Composable
internal fun MultitaskDiagram(
    plan: MultitaskLayout, modifier: Modifier, ink: Color, keepAspect: Boolean = false,
) {
    val secondary = OpalPalette.TextSecondary
    Canvas(modifier) {
        val top = if (plan.split == null) plan.toolbar.bottom else plan.workspaceTop
        val width = plan.toolbar.width.coerceAtLeast(1)
        val height = (plan.canvasBottom - top).coerceAtLeast(1)
        val fit = minOf(size.width / width, size.height / height)
        val sx = if (keepAspect) fit else size.width / width
        val sy = if (keepAspect) fit else size.height / height
        val dx = (size.width - width * sx) / 2f
        val dy = (size.height - height * sy) / 2f
        val margin = if (keepAspect) 1.dp.toPx() else .55.dp.toPx()
        for ((id, cell) in plan.slots) {
            val w = cell.width * sx
            val h = cell.height * sy
            val gap = minOf(margin, minOf(w, h) * .18f)
            val radius = minOf(if (keepAspect) 3.dp.toPx() else 1.7.dp.toPx(), minOf(w, h) * .24f)
            val color = when {
                id == plan.primary -> ink
                plan.isMain(id) -> ink.copy(alpha = .72f)
                else -> secondary.copy(alpha = .44f)
            }
            drawRoundRect(color, Offset(dx + cell.left * sx + gap, dy + (cell.top - top) * sy + gap),
                Size(w - 2 * gap, h - 2 * gap), CornerRadius(radius))
        }
    }
}

@Composable
internal fun MultitaskLayoutButton(
    layout: MultitaskLayout, size: Dp = MultitaskToolbar.TILE_DP.dp, named: Boolean = false, onClick: () -> Unit,
) {
    val title = stringResource(R.string.multitask_layouts)
    val plan = if (layout.slots.size > 1) layout else remember(layout.preset, layout.custom) {
        multitaskDiagramSample(layout.preset, layout.custom)
    }
    Row(Modifier.size(if (named) MultitaskToolbar.LAYOUT_DP.dp else size, size)
        .clip(OpalShapes.control).pointerHoverIcon(PointerIcon.Hand)
        .semantics { contentDescription = title }.desktopMotionClick(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        MultitaskDiagram(plan, Modifier.size(26.dp, 19.dp), OpalPalette.AccentBlue)
        if (named) OpalText(title, Modifier.padding(start = 6.dp), fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
internal fun MultitaskPresetChoice(
    name: String, active: Boolean, modifier: Modifier,
    preset: MultitaskPreset = MultitaskPreset.AUTO, grid: MultitaskGrid? = null, onClick: () -> Unit,
) {
    val sample = remember(preset, grid) { multitaskDiagramSample(preset, grid) }
    val tint = if (active) OpalPalette.AccentBlue else OpalPalette.TextSecondary
    Row(modifier.heightIn(min = 52.dp).clip(OpalShapes.control)
        .background(if (active) OpalPalette.ChipActiveFill else OpalPalette.GlassSurface)
        .border(if (active) 1.dp else .6.dp, if (active) tint else OpalPalette.BorderHairline, OpalShapes.control)
        .semantics { selected = active }.pointerHoverIcon(PointerIcon.Hand)
        .clickable(role = Role.RadioButton, onClick = onClick)
        .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        MultitaskDiagram(sample, Modifier.size(38.dp, 28.dp), tint)
        OpalText(name, Modifier.weight(1f), fontSize = 13.sp, maxLines = 2,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium)
    }
}
