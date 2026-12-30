package io.github.lengsukq.opaldesk.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal object SegmentFit {
    fun singleRow(availablePx: Int, count: Int, widestLabelPx: Int, horizontalPaddingPx: Float,
        gapPx: Float, outerPaddingPx: Float): Boolean {
        if (count <= 0) return true
        val width = (availablePx - outerPaddingPx - gapPx * (count - 1)) / count
        return width >= widestLabelPx + horizontalPaddingPx
    }
}

/** Use the actual localized labels and font size; short strings retain the existing sliding capsule. */
@Composable
internal fun AdaptiveSegmentContainer(options: List<String>, modifier: Modifier,
    collapsed: @Composable () -> Unit, expanded: @Composable () -> Unit) {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val fits = remember(options, constraints.maxWidth, density, textMeasurer) {
            val style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            val widest = options.maxOfOrNull {
                textMeasurer.measure(AnnotatedString(it), style, softWrap = false, maxLines = 1).size.width
            } ?: 0
            with(density) {
                SegmentFit.singleRow(constraints.maxWidth, options.size, widest, 12.dp.toPx(), 3.dp.toPx(), 6.dp.toPx())
            }
        }
        if (fits) expanded() else collapsed()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WrappedOpalSegments(options: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit,
    disabledIndices: Set<Int>, onDisabledSelect: ((Int) -> Unit)?) {
    val colors = LocalOpalColors.current
    FlowRow(Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEachIndexed { index, label ->
            val disabled = index in disabledIndices
            val selected = !disabled && index == selectedIndex
            val shape = OpalShapes.control
            val ink = opalControlInk(
                if (selected) colors.segmentedSelected else colors.segmentedTrack,
                if (selected) colors.segmentedSelectedBorder else colors.borderHairline,
                if (disabled) colors.textMuted else if (selected) colors.textPrimary else colors.textSecondary,
                enabled = !disabled,
            )
            Box(Modifier.heightIn(min = 44.dp).clip(shape)
                .background(ink.fill)
                .border(.8.dp, ink.rim, shape)
                .then(if (!disabled) Modifier.selectable(selected, interactionSource = ink.source, indication = null, role = Role.Tab) { onSelect(index) }
                    else if (onDisabledSelect != null) Modifier.clickable { onDisabledSelect(index) }
                    else Modifier.selectable(selected = false, enabled = false, role = Role.Tab, onClick = {}))
                .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center) {
                OpalText(label, fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = ink.glyph)
            }
        }
    }
}
