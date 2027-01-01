package io.github.lengsukq.opaldesk.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.window.BitrateSteps
import kotlin.math.roundToInt

/**
 * Settings use denser headers and wider value columns than the workstation home.
 * This local changes that information layout only; card materials always come from
 * the same host surface as every other console page.
 */
internal val LocalSettingsCompactLayout = staticCompositionLocalOf { false }

@Composable
internal fun SettingsDivider() {
    Box(Modifier.fillMaxWidth().height(0.75.dp).background(OpalPalette.DividerColor))
}

/** Inline so that it works in a desktop window without a second Android window or input focus. */
@Composable
internal fun SettingChoice(
    title: String,
    labels: List<String>,
    selected: Int,
    modifier: Modifier = Modifier,
    valueLabel: String = labels.getOrNull(selected).orEmpty(),
    onSelect: (Int) -> Unit,
) {
    var expanded by remember(labels, selected) { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clip(OpalShapes.control).clickable(role = Role.Button) { expanded = !expanded }
            .padding(vertical = 6.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (title.isNotBlank()) OpalText(title, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium)
            OpalText(valueLabel.ifEmpty { packStringResource(R.string.setting_choose) },
                Modifier.weight(1f), textAlign = if (title.isBlank()) TextAlign.Start else TextAlign.End, color = OpalPalette.TextSecondary)
            OpalGlyphIcon(if (expanded) ChromeGlyph.CHEVRON_UP else ChromeGlyph.CHEVRON_DOWN,
                OpalPalette.TextSecondary, 16.dp)
        }
        if (expanded) Column(Modifier.fillMaxWidth().selectableGroup()
            .clip(HostContentShapes.inset)
            .background(OpalPalette.ChipFill)
            .border(0.75.dp, OpalPalette.BorderHairline, HostContentShapes.inset)) {
            labels.forEachIndexed { index, label ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .selectable(index == selected, role = Role.RadioButton, onClick = {
                        expanded = false
                        onSelect(index)
                    }).padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    OpalText(label, Modifier.weight(1f))
                    if (index == selected) OpalText("✓", color = OpalPalette.AccentBlue, fontSize = 18.sp)
                }
            }
        }
    }
}

@Composable
internal fun SteppedSetting(
    title: String, labels: List<String>, index: Int, onSelect: (Int) -> Unit,
) {
    var draft by remember(index, labels) { mutableStateOf<Int?>(null) }
    val current = labels[draft ?: index]
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        OpalText(title, Modifier.weight(1f), fontWeight = FontWeight.Medium)
        OpalText(current, color = OpalPalette.TextSecondary)
    }
    OpalGlassSlider(index.toFloat(), 0f..labels.lastIndex.toFloat(),
        onCommit = { next -> next.roundToInt().takeIf { it != index }?.let(onSelect) },
        modifier = Modifier.fillMaxWidth().semantics { stateDescription = "$title $current" },
        onDraft = { draft = it?.roundToInt() }, step = 1f)
}

@Composable
internal fun CastBitrateControl(kbps: Int, onCommit: (Int) -> Unit) {
    val choices = BitrateSteps.choices(kbps)
    var manual by remember { mutableIntStateOf(BitrateSteps.INITIAL_MANUAL) }
    val title = packStringResource(R.string.setting_bitrate)
    Column(Modifier.fillMaxWidth()) {
        OpalSwitchRow("$title · " + packStringResource(R.string.common_auto), "",
            checked = kbps == 0, onCheckedChange = { enabled ->
                if (kbps > 0) manual = kbps
                onCommit(if (enabled) 0 else manual)
            })
        if (kbps > 0) SteppedSetting(packStringResource(R.string.setting_manual),
            choices.map(BitrateSteps::label), choices.indexOf(kbps)) { onCommit(choices[it]) }
    }
}
