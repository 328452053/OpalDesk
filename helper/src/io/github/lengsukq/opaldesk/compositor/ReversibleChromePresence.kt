package io.github.lengsukq.opaldesk.compositor

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import io.github.lengsukq.opaldesk.prefs.DesktopChromeAppearance
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.foundation.layout.offset
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.ui.unit.IntOffset
import io.github.lengsukq.opaldesk.ui.DesktopMotionStyle
import io.github.lengsukq.opaldesk.ui.LocalDesktopChromeAppearance

/** Cancel on retarget; no timers or detached jobs can remove a newly opened panel.
 * Callers retire their actual input owner immediately via PanelExitLayer. */
@Composable
internal fun ReversibleChromePresence(visible: Boolean, draw: @Composable (() -> Float) -> Unit) {
    val appearance = LocalDesktopChromeAppearance.current
    if (appearance.speed == 0) {
        if (visible) draw { 1f }
        return
    }
    var retained by remember { mutableStateOf(false) }
    if (!visible && !retained) return
    val motion = remember { ChromePresenceMotion() }
    SideEffect { if (visible) retained = true }
    LaunchedEffect(visible, appearance.speed) {
        motion.settle(visible, appearance)
        if (!visible) retained = false
    }
    draw { motion.progress }
}

internal fun Modifier.movingMenuAnchor(target: IntOffset): Modifier = composed {
    val appearance = LocalDesktopChromeAppearance.current
    val current = animateIntOffsetAsState(target, DesktopMotionStyle.SNAP.spec(appearance), label = "contextMenuAnchor")
    offset { if (appearance.speed == 0) target else current.value }
}

internal class ChromePresenceMotion {
    private val amount = Animatable(0f)
    val progress: Float get() = amount.value

    suspend fun settle(visible: Boolean, appearance: DesktopChromeAppearance) {
        val target = if (visible) 1f else 0f
        if (appearance.speed == 0) amount.snapTo(target) else {
            val style = if (visible) DesktopMotionStyle.PANEL_ENTER else DesktopMotionStyle.PANEL_EXIT
            amount.animateTo(target, style.spec(appearance))
        }
    }
}

/** The retiring page is only a cached chrome display list: sliders and toggles are gone on selection. */
@Composable
internal fun CommandPageTransition(page: Int, modifier: Modifier, content: @Composable (Int) -> Unit) {
    CommandContentTransition(page, modifier, { from, to -> if (to >= from) 1 else -1 }, content)
}

@Composable
internal fun <T : Any> CommandContentTransition(
    page: T, modifier: Modifier, direction: (T, T) -> Int, content: @Composable (T) -> Unit,
) {
    val style = LocalDesktopChromeAppearance.current
    if (style.speed == 0) {
        androidx.compose.foundation.layout.Box(modifier) { key(page) { content(page) } }
        return
    }
    val selected = rememberUpdatedState(page)
    AnimatedContent(page, modifier, transitionSpec = {
        val sign = direction(initialState, targetState)
        val enter = DesktopMotionStyle.PANEL_ENTER
        val exit = DesktopMotionStyle.PANEL_EXIT
        (fadeIn(enter.spec(style)) + slideInHorizontally(enter.spec(style)) { sign * it / 18 } togetherWith
            fadeOut(exit.spec(style)) + slideOutHorizontally(exit.spec(style)) { -sign * it / 18 }).using(null)
    }, label = "commandPage") { id ->
        val current = id == selected.value
        PanelExitLayer(current, { 1f }, Modifier) { if (current) content(id) }
    }
}
