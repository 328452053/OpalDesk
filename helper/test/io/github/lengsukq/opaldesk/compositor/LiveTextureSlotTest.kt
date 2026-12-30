package io.github.lengsukq.opaldesk.compositor

import org.junit.Assert.*
import org.junit.Test

class LiveTextureSlotTest {
    // Equal values deliberately have different producer identities.
    private data class Producer(val window: Int)

    @Test fun lateDestructionKeepsTheReplacementAndItsFirstFrameValid() {
        val slot = LiveTextureSlot<Producer>()
        val old = Producer(3)
        val replacement = Producer(3)
        slot.attach(old)
        slot.attach(replacement)
        assertFalse(slot.owns(old))               // late size and update callbacks ignored
        assertFalse(slot.clearIfCurrent(old))      // no unregister, hover exit or readiness reset
        assertTrue(slot.owns(replacement))
        assertTrue(slot.clearIfCurrent(replacement))
        assertFalse(slot.clearIfCurrent(replacement))
    }

    @Test fun callbackAfterDisposalCannotTouchTheNextAttachment() {
        val slot = LiveTextureSlot<Producer>()
        val disposed = Producer(7)
        slot.attach(disposed)
        assertSame(disposed, slot.clear())
        val next = Producer(8)
        slot.attach(next)
        assertFalse(slot.clearIfCurrent(disposed))
        assertSame(next, slot.clear())
        assertNull(slot.clear())
    }
}
