package io.github.lengsukq.opaldesk.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.lengsukq.opaldesk.ui.packStringResource as stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.prefs.ProfileConfigStore
import java.util.Locale
import kotlin.math.roundToInt

/** Formatting and clamping shared by sliders, exact entry and reset. */
internal object NumericValuePolicy {
    fun parseDpi(text: String): Int? {
        val digits = text.trim()
        if (digits.any { it !in '0'..'9' }) return null
        return digits.toIntOrNull()?.takeIf { it in ProfileConfigStore.MIN_DPI..ProfileConfigStore.MAX_DPI }
    }

    fun normalize(value: Float, range: ClosedFloatingPointRange<Float>, step: Float): Float {
        val safe = if (value.isFinite()) value.coerceIn(range) else range.start
        return if (step > 0f) (range.start + ((safe - range.start) / step).roundToInt() * step).coerceIn(range) else safe
    }
    fun parse(text: String, range: ClosedFloatingPointRange<Float>, displayFactor: Float, step: Float): Float? =
        text.trim().replace(',', '.').toFloatOrNull()?.takeIf { it.isFinite() }
            ?.let { normalize(it / displayFactor, range, step) }
}

/** One interaction model for all bounded numeric settings. Expensive operations commit only once. */
@Composable
internal fun OpalNumericControl(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    defaultValue: Float,
    onCommit: (Float) -> Unit,
    modifier: Modifier = Modifier,
    suffix: String = "",
    displayFactor: Float = 1f,
    decimals: Int = 0,
    step: Float = 0f,
    exactDpi: Boolean = false,
    commitUnchanged: Boolean = false,
    resetLabel: String? = null,
    title: String = "",
) {
    fun format(v: Float) = String.format(Locale.US, "%.${decimals}f", v * displayFactor)
    val focus = LocalFocusManager.current
    val committed = NumericValuePolicy.normalize(value, range, step)
    var editing by remember(value, range) { mutableStateOf(false) }
    var text by remember(value, range) { mutableStateOf(format(committed)) }
    var dragText by remember { mutableStateOf<String?>(null) }
    val parsed = if (exactDpi) {
        NumericValuePolicy.parseDpi(text)?.toFloat()
    } else {
        NumericValuePolicy.parse(text, range, displayFactor, step)
    }
    fun commit(v: Float) {
        val next = NumericValuePolicy.normalize(v, range, step)
        if (editing) focus.clearFocus()
        editing = false
        text = format(next)
        if (commitUnchanged || next != committed) onCommit(next)
    }
    fun applyText() {
        if (dragText != null) return
        if (exactDpi) {
            val dpi = NumericValuePolicy.parseDpi(text) ?: return
            commit(dpi.toFloat())
        } else parsed?.let(::commit)
    }
    Column(modifier) {
        val amount = (dragText ?: format(committed)) + suffix
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title.isNotEmpty()) OpalText(title, Modifier.weight(1f), fontSize = 15.sp)
            else if (!editing) SliderTrack(committed, range, step, amount, Modifier.weight(1f), ::commit) {
                dragText = it?.let(::format)
            }
            OpalText("$amount  ›", modifier = Modifier.heightIn(min = 48.dp)
                .clickable(role = Role.Button) {
                    text = format(committed)
                    editing = !editing
                }.wrapContentHeight().padding(horizontal = 4.dp), fontFamily = FontFamily.Monospace,
                color = hostReadableAccent(OpalPalette.AccentBlue, OpalPalette.GlassSurface))
        }
        if (editing) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OpalTextInput(value = text, onValueChange = { text = it.take(16) },
                    placeholder = format(committed), modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = if (exactDpi) KeyboardType.Number else KeyboardType.Decimal,
                        imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { applyText() }))
                OpalText(suffix, color = OpalPalette.TextSecondary)
            }
            if (exactDpi && parsed == null) DpiInputError()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                OpalButton(resetLabel ?: stringResource(R.string.numeric_reset), { commit(defaultValue) }, compact = true, filled = false)
                OpalButton(stringResource(R.string.numeric_apply), ::applyText, compact = true, enabled = parsed != null)
            }
        } else if (title.isNotEmpty()) {
            SliderTrack(committed, range, step, "$title $amount", Modifier.fillMaxWidth(), ::commit) {
                dragText = it?.let(::format)
            }
        }
    }
}

@Composable
private fun SliderTrack(
    value: Float, range: ClosedFloatingPointRange<Float>, step: Float, label: String,
    modifier: Modifier, commit: (Float) -> Unit, draft: (Float?) -> Unit,
) {
    OpalGlassSlider(value = value, valueRange = range, step = step, onCommit = commit, onDraft = draft,
        modifier = modifier.semantics { stateDescription = label })
}

@Composable
private fun DpiTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier,
    enabled: Boolean,
    label: String,
    onDone: () -> Unit,
) {
    OpalTextInput(
        value = value, onValueChange = onValueChange, placeholder = placeholder,
        modifier = modifier.semantics { contentDescription = label }, enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { if (enabled) onDone() }),
    )
}

@Composable
private fun DpiInputError() {
    OpalText(stringResource(R.string.dpi_integer_required, ProfileConfigStore.MIN_DPI, ProfileConfigStore.MAX_DPI),
        color = OpalPalette.AccentDanger, fontSize = 11.sp)
}

/** Only absolute overrides belong in the field. Percentages use a separate tagged encoding. */
@Composable
internal fun AppDpiInput(pkg: String, preference: Int, enabled: Boolean = true, onCommit: (Int) -> Unit) {
    val focus = LocalFocusManager.current
    val label = stringResource(R.string.app_dpi_fixed)
    var text by remember(pkg, preference) {
        mutableStateOf(preference.takeIf { it in ProfileConfigStore.MIN_DPI..ProfileConfigStore.MAX_DPI }?.toString().orEmpty())
    }
    val dpi = NumericValuePolicy.parseDpi(text)
    fun applyDpi() {
        if (!enabled) return
        val next = NumericValuePolicy.parseDpi(text) ?: return
        text = next.toString()
        focus.clearFocus()
        if (next != preference) onCommit(next)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OpalText(label, fontSize = 12.sp)
        DpiTextField(text, { text = it }, "${ProfileConfigStore.MIN_DPI}–${ProfileConfigStore.MAX_DPI}",
            Modifier.weight(1f), enabled, label, ::applyDpi)
        OpalButton(label = stringResource(R.string.numeric_apply), compact = true,
            enabled = enabled && dpi != null && dpi != preference, onClick = ::applyDpi)
    }
    if (text.isNotEmpty() && dpi == null) DpiInputError()
}
