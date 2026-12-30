package io.github.lengsukq.opaldesk.compositor

import androidx.compose.animation.core.animateRectAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.dp
import io.github.lengsukq.opaldesk.ui.*

/** Paint a single continuous outline in the list's coordinates. The rows and their hit regions never move. */
@Composable
internal fun MultitaskQuickChoices(
    choices: List<MultitaskPresetPreview>, selected: String, current: String,
    name: @Composable (String) -> String, choose: (String) -> Unit,
) {
    val measured = remember(choices.map { it.key }) { mutableStateMapOf<String, Rect>() }
    Box(Modifier.fillMaxWidth().clipToBounds()) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (option in choices) key(option.key) {
                MultitaskPresetChoice(name(option.key), selected == option.key, Modifier.fillMaxWidth()
                    .onGloballyPositioned {
                        val bounds = Rect(it.positionInParent(), Size(it.size.width.toFloat(), it.size.height.toFloat()))
                        if (measured[option.key] != bounds) measured[option.key] = bounds
                    }, option, current == option.key) { choose(option.key) }
            }
        }
        measured[selected]?.let { bounds ->
            val appearance = LocalDesktopChromeAppearance.current
            val highlight = animateRectAsState(bounds, DesktopMotionStyle.FOCUS.spec(appearance), label = "layoutChoice")
            val color = OpalPalette.AccentBlue
            Canvas(Modifier.matchParentSize()) {
                val r = if (appearance.speed == 0) bounds else highlight.value
                val inset = 1.dp.toPx()
                if (r.width > inset * 2 && r.height > inset * 2) {
                    drawRoundRect(color.copy(alpha = .85f), Offset(r.left + inset, r.top + inset),
                        Size(r.width - 2 * inset, r.height - 2 * inset), CornerRadius(12.dp.toPx()), style = Stroke(inset))
                }
            }
        }
    }
}
