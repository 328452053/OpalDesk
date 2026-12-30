package io.github.lengsukq.opaldesk.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import io.github.lengsukq.opaldesk.prefs.DesktopChromeAppearance

internal enum class DesktopExtent {
    WINDOW, MAXIMIZED, FULLSCREEN;

    fun transitionTo(next: DesktopExtent): DesktopMotionStyle = when {
        this == next -> DesktopMotionStyle.SNAP
        this == FULLSCREEN || next == FULLSCREEN -> DesktopMotionStyle.FULLSCREEN
        else -> DesktopMotionStyle.MAXIMIZE
    }
}

/**
 * One clock for all four edges. A reversal resumes from the displayed rectangle, not
 * the last committed layout. Pointer movement does not enqueue a coroutine per MOVE.
 */
internal class DesktopBoundsMotion(initial: Rect, private var extent: DesktopExtent) {
    var visual by mutableStateOf(initial)
        private set
    private var velocity = Rect.Zero
    private var revision = 0L

    fun follow(bounds: Rect, next: DesktopExtent) {
        ++revision
        visual = bounds
        velocity = Rect.Zero
        extent = next
    }

    suspend fun moveTo(bounds: Rect, next: DesktopExtent, appearance: DesktopChromeAppearance,
        style: DesktopMotionStyle = extent.transitionTo(next)) {
        val durationMs = style.duration(appearance)
        val start = visual
        val entryVelocity = velocity
        val current = ++revision
        extent = next
        if (start == bounds || durationMs <= 0) {
            visual = bounds
            velocity = Rect.Zero
            return
        }
        val interrupted = entryVelocity != Rect.Zero
        val spec = if (interrupted) tween<Float>(durationMs, easing = LinearEasing) else style.spec<Float>(appearance)
        val segment = DesktopBoundsSegment(start, bounds, entryVelocity, durationMs / 1000f)
        animate(0f, 1f, animationSpec = spec) { progress, rate ->
            if (revision == current) {
                visual = segment.position(progress, interrupted)
                velocity = segment.velocity(progress, rate, interrupted)
            }
        }
        if (revision == current) {
            visual = bounds
            velocity = Rect.Zero
        }
    }
}

/** Read visual only during drawing; the caller measures its real content once at the target. */
@Composable
internal fun rememberDesktopBoundsMotion(
    bounds: Rect, extent: DesktopExtent, immediate: Boolean, appearance: DesktopChromeAppearance,
): DesktopBoundsMotion {
    val motion = remember { DesktopBoundsMotion(bounds, extent) }
    if (immediate || appearance.speed == 0) {
        SideEffect { motion.follow(bounds, extent) }
    } else {
        LaunchedEffect(bounds, extent, appearance.speed) { motion.moveTo(bounds, extent, appearance) }
    }
    return motion
}
