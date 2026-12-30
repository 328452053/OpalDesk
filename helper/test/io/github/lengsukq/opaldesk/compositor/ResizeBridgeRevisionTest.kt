package io.github.lengsukq.opaldesk.compositor

import org.junit.Assert.*
import org.junit.Test

class ResizeBridgeRevisionTest {
    @Test fun aFinishedOrSupersededResizeCannotReleaseItsSuccessor() {
        val revisions = ResizeBridgeRevision()
        val first = revisions.replace()
        val second = revisions.replace()
        assertFalse(revisions.owns(first))
        assertTrue(revisions.owns(second))
        revisions.clear()
        assertFalse(revisions.owns(second))
        val third = revisions.replace()
        assertTrue(third > second)
        assertFalse(revisions.owns(first))
        assertFalse(revisions.owns(second))
        assertTrue(revisions.owns(third))
    }

    @Test fun asynchronousReadbackCannotSurviveAReplacementAndClearBackToIdle() {
        val revisions = ResizeBridgeRevision()
        val inFlight = revisions.epoch
        revisions.replace()
        revisions.clear()
        assertEquals(0L, revisions.current)
        assertTrue(revisions.epoch > inFlight)
        val next = revisions.epoch
        revisions.clear()
        assertTrue(revisions.epoch > next)
    }

    @Test fun pendingReadbackDoesNotSurviveRemountEvenWhenTheWindowIdAndEpochAreUnchanged() {
        val originalMount = Any()
        val revisions = ResizeBridgeRevision()
        val readback = ResizeReadbackOwner(originalMount, revisions.epoch)
        assertTrue(readback.matches(originalMount, revisions.epoch))
        assertFalse(readback.matches(Any(), revisions.epoch))
        assertFalse(readback.matches(null, revisions.epoch))
        revisions.replace()
        revisions.clear()
        assertFalse(readback.matches(originalMount, revisions.epoch))
    }
}
