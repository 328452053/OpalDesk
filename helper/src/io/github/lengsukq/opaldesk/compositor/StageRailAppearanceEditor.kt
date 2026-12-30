package io.github.lengsukq.opaldesk.compositor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.prefs.StageModeConfig
import io.github.lengsukq.opaldesk.prefs.StageRailDensity
import io.github.lengsukq.opaldesk.prefs.StageRailPosition
import io.github.lengsukq.opaldesk.ui.*

/** A local preview, not the real rail. Moving its own menu mid-selection loses the pointer. */
@Composable
internal fun StageRailAppearanceEditor(
    config: StageModeConfig, effectiveEdge: StageRailPosition, zh: Boolean, enabled: Boolean,
    onCancel: () -> Unit, onApply: (StageRailPosition, StageRailDensity) -> Unit,
) {
    var edge by remember(config.railPosition) { mutableStateOf(config.railPosition) }
    var density by remember(config.railDensity) { mutableStateOf(config.railDensity) }
    val side = edge.takeUnless { it == StageRailPosition.AUTO } ?: effectiveEdge
    val ink = OpalPalette.AccentBlue
    val outline = OpalPalette.BorderSubtle
    Canvas(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 12.dp, vertical = 6.dp)) {
        val horizontal = side == StageRailPosition.TOP || side == StageRailPosition.BOTTOM
        val depth = when (density) {
            StageRailDensity.STANDARD -> .23f
            StageRailDensity.COMPACT -> .16f
            StageRailDensity.ICONS -> .10f
        }
        val bar = if (horizontal) Size(size.width, size.height * depth) else Size(size.width * depth, size.height)
        val start = Offset(if (side == StageRailPosition.RIGHT) size.width - bar.width else 0f,
            if (side == StageRailPosition.BOTTOM) size.height - bar.height else 0f)
        val radius = CornerRadius(4.dp.toPx())
        drawRoundRect(outline, cornerRadius = radius, style = Stroke(1.dp.toPx()))
        drawRoundRect(ink.copy(alpha = .7f), start, bar, radius)
    }
    OpalText(if (zh) "预览栏位置" else "Rail position", fontSize = 12.sp)
    OpalSegmentedRow(if (zh) listOf("自动", "左", "右", "上", "下") else listOf("Auto", "Left", "Right", "Top", "Bottom"),
        selectedIndex = edge.ordinal, onSelect = { if (enabled) edge = StageRailPosition.entries[it] })
    OpalText(if (zh) "预览栏大小" else "Rail size", fontSize = 12.sp)
    OpalSegmentedRow(if (zh) listOf("标准", "紧凑", "图标") else listOf("Standard", "Compact", "Icons"),
        selectedIndex = density.ordinal, onSelect = { if (enabled) density = StageRailDensity.entries[it] })
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WorkspaceAction(if (zh) "返回" else "Back", onCancel, Modifier.weight(1f))
        WorkspaceAction(if (zh) "应用" else "Apply", { onApply(edge, density) }, Modifier.weight(1f),
            primary = true, enabled = enabled && (edge != config.railPosition || density != config.railDensity))
    }
}
