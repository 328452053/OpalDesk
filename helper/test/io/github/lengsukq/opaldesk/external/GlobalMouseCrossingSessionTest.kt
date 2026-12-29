package io.github.lengsukq.opaldesk.external

import io.github.lengsukq.opaldesk.external.GlobalMouseCrossingSession.Mode
import org.junit.Assert.*
import org.junit.Test

class GlobalMouseCrossingSessionTest {
    @Test fun onlyOneObserverOwnsTheDwellEvenDuringHandoffs() {
        val session = GlobalMouseCrossingSession(7)
        assertTrue(session.mode.windowHover)
        assertFalse(session.mode.requested)
        val start = session.begin(true)
        assertFalse(session.mode.windowHover)
        assertTrue(session.acknowledge(start, 0))
        assertTrue(session.acknowledge(start, 7))
        assertEquals(Mode.ACTIVE, session.mode)
        assertFalse(session.mode.windowHover)
        val stop = session.begin(false)
        assertFalse(session.mode.windowHover)
        assertFalse(session.acknowledge(start, 0))
        assertFalse(session.acknowledge(stop, 0))
        assertTrue(session.resumeWindow(stop, unavailable = false))
        assertEquals(Mode.WINDOW, session.mode)
        assertTrue(session.mode.windowHover)
    }

    @Test fun staleLayoutAndForeignDisplayCannotActivateGlobalMode() {
        val session = GlobalMouseCrossingSession(7)
        val previous = session.begin(true)
        val current = session.begin(true)
        assertFalse(session.acknowledge(previous, 7))
        assertFalse(session.resumeWindow(previous, unavailable = true))
        assertFalse(session.acknowledge(current, 8))
        assertFalse(session.acknowledge(current, -1))
        assertEquals(Mode.STARTING, session.mode)
        assertTrue(session.resumeWindow(current, unavailable = true))
        assertEquals(Mode.FALLBACK, session.mode)
        assertFalse(session.acknowledge(current, 7))
        assertTrue(session.mode.windowHover)
        assertFalse(session.mode.requested)
    }

    @Test fun monitorLossRestoresWindowModeAndNewSessionRequiresExplicitOptIn() {
        val session = GlobalMouseCrossingSession(4)
        val token = session.begin(true)
        assertTrue(session.acknowledge(token, 4))
        assertTrue(session.requestPositioning(true))
        assertTrue(session.resumeWindow(token, unavailable = true))
        assertTrue(session.mode.windowHover)
        assertFalse(session.positionCursor)
        assertFalse(session.requestPositioning(true))
        val reconnect = GlobalMouseCrossingSession(4)
        assertEquals(Mode.WINDOW, reconnect.mode)
        assertFalse(reconnect.positionCursor)
        assertFalse(reconnect.acknowledge(token, 4))
        assertTrue(reconnect.mode.windowHover)
    }

    @Test fun positioningRequiresActiveGlobalModeAndAcceptsChangesOnlyOnce() {
        val session = GlobalMouseCrossingSession(4)
        assertFalse(session.requestPositioning(true))
        val token = session.begin(true)
        assertFalse(session.requestPositioning(true))
        assertTrue(session.acknowledge(token, 0))
        assertFalse(session.positionCursor)
        assertTrue(session.requestPositioning(true))
        assertTrue(session.positionCursor)
        assertFalse(session.requestPositioning(true))
        assertTrue(session.requestPositioning(false))
        assertFalse(session.positionCursor)
    }

    @Test fun positioningSurvivesLayoutRefreshButNotStopOrReselection() {
        val session = GlobalMouseCrossingSession(4)
        val first = session.begin(true)
        assertTrue(session.acknowledge(first, 0))
        assertTrue(session.requestPositioning(true))
        val refresh = session.begin(true)
        assertFalse(session.resumeWindow(first, unavailable = true))
        assertTrue(session.positionCursor)
        assertTrue(session.acknowledge(refresh, 4))
        assertTrue(session.positionCursor)
        assertFalse(GlobalMouseCrossingSession(4).positionCursor)
        val stop = session.begin(false)
        assertFalse(session.positionCursor)
        assertFalse(session.requestPositioning(true))
        assertTrue(session.resumeWindow(stop, unavailable = false))
        assertTrue(session.acknowledge(session.begin(true), 4))
        assertFalse(session.positionCursor)
    }
}
