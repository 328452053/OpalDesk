package io.github.lengsukq.opaldesk.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role

internal enum class ControlContact { DISABLED, REST, HOVER, DOWN }

internal fun controlContact(enabled: Boolean, down: Boolean, hover: Boolean, focus: Boolean): ControlContact = when {
    !enabled -> ControlContact.DISABLED
    down -> ControlContact.DOWN
    hover || focus -> ControlContact.HOVER
    else -> ControlContact.REST
}

/** One source for hit/testing and all three optical layers. No geometry or touch bounds are scaled. */
internal class OpalControlInk(
    val source: MutableInteractionSource, val fill: Color, val rim: Color, val glyph: Color,
) {
    fun click(enabled: Boolean = true, onClick: () -> Unit): Modifier =
        Modifier.clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
}

@Composable
internal fun opalControlInk(
    fill: Color, rim: Color, glyph: Color, enabled: Boolean = true,
): OpalControlInk {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val contact = controlContact(enabled, pressed, hovered, focused)
    val boost = when (contact) {
        ControlContact.DOWN -> .17f
        ControlContact.HOVER -> .09f
        else -> 0f
    }
    val motion = if (contact == ControlContact.DOWN) DesktopMotionStyle.PRESS else DesktopMotionStyle.RELEASE
    val appearance = LocalDesktopChromeAppearance.current
    val light = if (OpalPalette.isDark) Color.White else Color.Black
    val surface = lerp(fill, light, boost)
    val edge = lerp(rim, light, (boost * 1.65f).coerceAtMost(1f))
    val icon = lerp(glyph, light, boost * .45f)
    // Include selection and disabled changes, not just pointer events. Snap in the same frame at 0×.
    val f by animateColorAsState(surface, motion.spec(appearance), label = "controlFill")
    val e by animateColorAsState(edge, motion.spec(appearance), label = "controlRim")
    val i by animateColorAsState(icon, motion.spec(appearance), label = "controlGlyph")
    return if (appearance.speed == 0) OpalControlInk(source, surface, edge, icon)
    else OpalControlInk(source, f, e, i)
}
