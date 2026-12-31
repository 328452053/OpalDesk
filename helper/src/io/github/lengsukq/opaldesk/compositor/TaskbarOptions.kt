package io.github.lengsukq.opaldesk.compositor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.bar.*
import io.github.lengsukq.opaldesk.prefs.*
import io.github.lengsukq.opaldesk.ui.*
import io.github.lengsukq.opaldesk.ui.packStringResource as stringResource

@Composable
internal fun TaskbarOptions(layout: TaskbarLayout, enabled: Boolean = true, onChange: (TaskbarLayout) -> Unit) {
    val left = stringResource(R.string.slot_taskbar_left)
    val right = stringResource(R.string.slot_taskbar_right)
    val disabled = if (enabled) emptySet() else setOf(0, 1, 2)
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        OpalText(stringResource(R.string.slot_taskbar_apps), fontSize = 13.sp, color = OpalPalette.TextSecondary)
        OpalSegmentedRow(listOf(left, stringResource(R.string.slot_taskbar_center), right), layout.apps.ordinal,
            { onChange(layout.copy(apps = TaskbarAlignment.entries[it])) }, disabledIndices = disabled)
        OpalText(stringResource(R.string.slot_taskbar_widgets), fontSize = 13.sp, color = OpalPalette.TextSecondary)
        OpalSegmentedRow(listOf(stringResource(R.string.slot_taskbar_auto), left, right), layout.widgets.ordinal,
            { onChange(layout.copy(widgets = TaskbarWidgetSide.entries[it])) }, disabledIndices = disabled)
        OpalText(stringResource(R.string.slot_taskbar_help),
            fontSize = 12.sp, color = OpalPalette.TextSecondary)
    }
}

@Composable
internal fun TaskbarPreview(layout: TaskbarLayout, icons: BarIconPreferences, modifier: Modifier) {
    val ctx = LocalContext.current
    val layouts by BarLayoutStore.observe(ctx).collectAsState()
    val dock = layouts[BarKind.DOCK] ?: BarComponentRegistry.default(BarKind.DOCK)
    val region = BarRegion.entries.indexOfFirst { BarComponentId.WIDGETS in dock.visibleItems(it) }
    val widgetLeft = layout.widgetsOnLeft(region)
    val tint = OpalPalette.TextPrimary
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp)) {
        val unit = minOf(16.dp, maxWidth / 15)
        val side = unit * 4.5f
        val widgets = @Composable {
            if (region >= 0) Box(Modifier.width(unit * 2).height(unit).background(
                OpalPalette.AccentBlue.copy(alpha = .15f), RoundedCornerShape(4.dp)), contentAlignment = Alignment.Center) {
                OpalText("12:30", fontSize = (unit.value * .56f).sp, maxLines = 1, color = OpalPalette.AccentBlue)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val centered = layout.apps == TaskbarAlignment.CENTER
            val withWidget = region >= 0
            val tools = unit * 2.25f
            Row(Modifier.width(if (centered || widgetLeft && withWidget) side else tools), horizontalArrangement = Arrangement.spacedBy(unit / 4),
                verticalAlignment = Alignment.CenterVertically) {
                for (id in listOf("apps", "search")) DockActionIcon(id, icons, tint, unit)
                if (widgetLeft) widgets()
            }
            Row(Modifier.weight(1f).padding(horizontal = unit / 4),
                horizontalArrangement = Arrangement.spacedBy(unit / 3, layout.apps.arrangement)) {
                for (id in listOf("shelf", "settings", "expose")) DockActionIcon(id, icons, tint, unit)
            }
            Row(Modifier.width(if (centered || !widgetLeft && withWidget) side else tools),
                horizontalArrangement = Arrangement.spacedBy(unit / 4, Alignment.End),
                verticalAlignment = Alignment.CenterVertically) {
                if (!widgetLeft) widgets()
                for (id in listOf("notification", "control")) DockActionIcon(id, icons, tint, unit)
            }
        }
    }
}
