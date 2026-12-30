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
}
