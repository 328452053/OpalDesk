package io.github.lengsukq.opaldesk.compositor

import org.junit.Assert.*
import org.junit.Test

class DockRevealPolicyTest {
    @Test fun slowInwardDragAccumulatesLikeOneFastMoveAtAnyDensity() {
        for (sign in listOf(-1f, 1f)) for (density in listOf(1f, 2f, 4f)) {
            val step = sign * density
            val gesture = DockRevealGesture(sign, 4f * density)
            repeat(3) { assertFalse(gesture.move(step)) }
            assertTrue(gesture.move(step))
            val fast = DockRevealGesture(sign, 4f * density)
            assertTrue(fast.move(4 * step))
        }
    }

    @Test fun outwardOrReversedMovementDoesNotRevealAndNextContactStartsFresh() {
        val gesture = DockRevealGesture(1f, 4f)
        assertFalse(gesture.move(-3f))
        assertFalse(gesture.move(5f))
        assertFalse(gesture.move(-1f))
        assertFalse(gesture.move(Float.NaN))
        gesture.reset()
        assertFalse(gesture.move(3f))
        gesture.reset()
        assertFalse(gesture.move(2f))
        assertTrue(gesture.move(2f))
    }
}
