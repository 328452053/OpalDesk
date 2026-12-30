package io.github.lengsukq.opaldesk.ui

import androidx.compose.ui.geometry.Rect

/**
 * Normal moves use the existing style's eased clock, interrupted moves a linear clock
 * with a smooth start/end and a short-lived tangent from the last drawn frame. A tangent's
 * influence tapers to zero in at most 64ms, so a reversal does not coast for a whole animation.
 * Compose supplies the clock for both (including the user's animation-duration multiplier).
 */
internal class DesktopBoundsSegment(
    private val start: Rect, end: Rect, private val entryVelocity: Rect, duration: Float,
) {
    private val delta = Rect(end.left - start.left, end.top - start.top, end.right - start.right, end.bottom - start.bottom)
    private val seconds = duration.coerceAtLeast(.001f)
    private val carrySeconds = minOf(seconds, .064f)

    fun position(p: Float, interrupted: Boolean): Rect {
        val fraction = if (interrupted) p * p * (3f - 2f * p) else p
        val elapsed = p * seconds
        val taper = if (interrupted) (1f - elapsed / carrySeconds).coerceIn(0f, 1f) else 0f
        val carry = elapsed * taper * taper
        val left = start.left + delta.left * fraction + entryVelocity.left * carry
        val top = start.top + delta.top * fraction + entryVelocity.top * carry
        return Rect(left, top,
            maxOf(left + 1f, start.right + delta.right * fraction + entryVelocity.right * carry),
            maxOf(top + 1f, start.bottom + delta.bottom * fraction + entryVelocity.bottom * carry))
    }

    fun velocity(p: Float, rate: Float, interrupted: Boolean): Rect {
        val speed = if (interrupted) 6f * p * (1f - p) / seconds else rate
        val span = p * seconds / carrySeconds
        val carry = if (interrupted && span < 1f) (1f - span) * (1f - 3f * span) else 0f
        return Rect(delta.left * speed + entryVelocity.left * carry, delta.top * speed + entryVelocity.top * carry,
            delta.right * speed + entryVelocity.right * carry, delta.bottom * speed + entryVelocity.bottom * carry)
    }
}
