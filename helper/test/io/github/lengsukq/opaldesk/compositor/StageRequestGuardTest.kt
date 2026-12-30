package io.github.lengsukq.opaldesk.compositor

import org.junit.Assert.*
import org.junit.Test

class StageRequestGuardTest {
    @Test fun onlyTheSameRequestInstanceCanUseItsLiveDockGrant() {
        val request = Pair(4, 5)
        var allowed = true
        val guard = request to { allowed }
        val live = requireNotNull(stageMoveSource(request, guard))
        assertTrue(live())
        allowed = false
        assertFalse(live())
        assertFalse(requireNotNull(stageMoveSource(Pair(4, 5), request to { true }))())
        assertNull(stageMoveSource(Pair(6, 5), guard))
        assertNull(stageMoveSource(request, null))
    }
}
