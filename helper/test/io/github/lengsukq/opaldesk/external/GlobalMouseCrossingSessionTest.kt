package io.github.lengsukq.opaldesk.external

import io.github.lengsukq.opaldesk.external.GlobalMouseCrossingSession.Mode
import org.junit.Assert.*
import org.junit.Test

class GlobalMouseCrossingSessionTest {
    @Test fun onlyOneObserverOwnsTheDwellEvenDuringHandoffs() {
        val session = GlobalMouseCrossingSession(7)
        assertTrue(session.mode.windowHover)
        assertFalse(session.mode.requested)
        val start = session.begin()
        assertFalse(session.mode.windowHover)
        assertTrue(session.acknowledge(start, 0))
        assertTrue(session.acknowledge(start, 7))
        assertEquals(Mode.ACTIVE, session.mode)
        assertFalse(session.mode.windowHover)
        assertTrue(session.resumeWindow(start))
        assertEquals(Mode.FALLBACK, session.mode)
        assertTrue(session.mode.windowHover)
        assertFalse(session.acknowledge(start, 0))
    }

    @Test fun staleLayoutAndForeignDisplayCannotActivateGlobalMode() {
        val session = GlobalMouseCrossingSession(7)
        val previous = session.begin()
        val current = session.begin()
        assertFalse(session.acknowledge(previous, 7))
        assertFalse(session.resumeWindow(previous))
        assertFalse(session.acknowledge(current, 8))
        assertFalse(session.acknowledge(current, -1))
        assertEquals(Mode.STARTING, session.mode)
        assertTrue(session.resumeWindow(current))
        assertEquals(Mode.FALLBACK, session.mode)
        assertFalse(session.acknowledge(current, 7))
        assertTrue(session.mode.windowHover)
        assertFalse(session.mode.requested)
    }

    @Test fun layoutChangeRequiresANewAcknowledgement() {
        val session = GlobalMouseCrossingSession(4)
        val first = session.begin()
        assertTrue(session.acknowledge(first, 0))
        val refresh = session.begin()
        assertFalse(session.resumeWindow(first))
        assertFalse(session.acknowledge(first, 4))
        assertTrue(session.acknowledge(refresh, 4))
        assertFalse(GlobalMouseCrossingSession(4).acknowledge(refresh, 4))
    }
}
