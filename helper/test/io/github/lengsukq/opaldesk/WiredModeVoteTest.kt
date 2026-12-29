package io.github.lengsukq.opaldesk

import io.github.lengsukq.opaldesk.diagnostics.DiagnosticSanitizer
import io.github.lengsukq.opaldesk.external.ExternalDisplayPolicy
import io.github.lengsukq.opaldesk.external.WindowModeSelection
import io.github.lengsukq.opaldesk.input.DisplayModeOutcome
import org.junit.Assert.*
import org.junit.Test

class WiredModeVoteTest {
    private val old = ExternalDisplayPolicy.DisplayModeCandidate(3, 3840, 2160, 30f)
    private val hd = ExternalDisplayPolicy.WindowRefreshVote(4, 60f)
    private val ultra = ExternalDisplayPolicy.WindowRefreshVote(3, 30f)

    @Test fun old4kWindowDoesNotFightExternalEdid() {
        val wired = ExternalDisplayPolicy.TYPE_EXTERNAL
        assertEquals(0, ExternalDisplayPolicy.windowRefreshVote(27, wired, false, 0, old).modeId)
        assertEquals(ExternalDisplayPolicy.WindowRefreshVote(0, 0f),
            ExternalDisplayPolicy.windowRefreshVote(27, wired, false, 60, old))
        assertEquals(ExternalDisplayPolicy.WindowRefreshVote(0, 59.94f),
            ExternalDisplayPolicy.windowRefreshVote(27, wired, false, 60, old.copy(refreshRate = 59.94f)))
        assertEquals(3, ExternalDisplayPolicy.windowRefreshVote(0, wired, false, 0, old).modeId)
        assertEquals(3, ExternalDisplayPolicy.windowRefreshVote(27, wired, true, 0, old).modeId)
        assertEquals(3, ExternalDisplayPolicy.windowRefreshVote(4, ExternalDisplayPolicy.TYPE_WIFI, false, 0, old).modeId)
    }

    @Test fun supersededTimeoutDoesNotClobberNewVoteAndRejectedChoiceRevertsToLastConfirmed() {
        val state = WindowModeSelection()
        state.begin(1, hd)
        state.finish(1, DisplayModeOutcome.PHYSICAL_CONFIRMED)
        state.begin(2, ultra)
        state.begin(3, null)
        assertFalse(state.finish(2, DisplayModeOutcome.UNCONFIRMED))
        assertNull(state.current)
        assertTrue(state.finish(3, DisplayModeOutcome.REJECTED))
        assertEquals(hd, state.current)
        state.begin(4, ultra)
        state.finish(4, DisplayModeOutcome.LOGICAL_SIZE)
        assertNull(state.current)
    }

    @Test fun wireEvidenceSurvivesLongOrdinaryLogTail() {
        val evidence = "12:10:57.292 I/Daemon: OPALDESK_EXT_MODE_VERIFY id=27 path=resolution requestHz=60 selected=1920x1080@60.0 active=3840x2160@30.0 outcome=NOT_OBSERVED rollback=unchanged"
        val kept = DiagnosticSanitizer.selectDaemonDiskTail(listOf(evidence) + List(520) { "ordinary-noise=$it" }, 350, 128 * 1024)
        assertTrue(kept.contains(evidence))
    }
}
