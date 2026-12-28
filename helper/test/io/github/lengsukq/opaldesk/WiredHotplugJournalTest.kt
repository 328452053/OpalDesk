package io.github.lengsukq.opaldesk

import io.github.lengsukq.opaldesk.diagnostics.WiredHotplugJournal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WiredHotplugJournalTest {
    private var elapsed = 0L
    private val lines = mutableListOf<String>()
    private val journal = WiredHotplugJournal({ elapsed }) { lines.add(it) }

    @Test fun connectedAtStartupThenSystemRemoveAndReenumerationUseOnlySystemEvidence() {
        observe(39)
        assertTrue(lines.isEmpty()) // A scan, including application startup, is not a hotplug.
        elapsed = 100
        journal.systemRemoved(39)
        assertTrue(lines.single().contains("event=REMOVED id=39 lastObservedMode=1920x1080@59.94 sinceAddMs=-1"))
        elapsed = 14_400
        journal.systemAdded(40)
        elapsed = 14_500
        observe(40)
        assertTrue(lines.last().contains("event=ADDED id=40"))
        assertTrue(lines.last().contains("enumerationDelayMs=100 prevRemovedId=39 sinceRemovalMs=14300"))
        journal.systemRemoved(39) // Queued, duplicate removal for the retired ID.
        observe(40)
        elapsed = 315_400
        journal.systemRemoved(40)
        assertEquals(3, lines.size)
        assertTrue(lines.last().contains("event=REMOVED id=40"))
        assertTrue(lines.last().contains("sinceAddMs=301000"))
    }

    @Test fun unknownAndUnclassifiedOutputsDoNotInventWiredLifecycleOrModes() {
        journal.systemAdded(0)
        journal.systemRemoved(0)
        journal.systemAdded(9)
        journal.systemRemoved(9) // Cast, wireless, or never positively identified.
        assertTrue(lines.isEmpty())
        journal.systemAdded(10)
        journal.observeWired(10, 0, 0, 0f)
        assertTrue(lines.single().contains("observedMode=unknown"))
        observe(10)
        journal.systemRemoved(10)
        assertTrue(lines.last().contains("lastObservedMode=1920x1080@59.94"))
        journal.systemAdded(88)
        elapsed = 15_000
        observe(88) // Stale ADD cannot be attributed to a late discovery.
        journal.systemRemoved(88)
        assertEquals(3, lines.size)
        assertTrue(lines.last().contains("sinceAddMs=-1"))
    }

    @Test fun diagnosticFloodIsBoundedAndCannotSilenceSubsequentRealReattach() {
        repeat(20) { id ->
            journal.systemAdded(id + 1)
            observe(id + 1)
            journal.systemRemoved(id + 1)
        }
        assertEquals(6, lines.size)
        elapsed = 6_000
        journal.systemAdded(40)
        observe(40)
        journal.systemRemoved(40)
        assertEquals(8, lines.size)
        assertTrue(lines[6].contains("prevRemovedId=20 sinceRemovalMs=6000 omitted=17"))
        assertTrue(lines[7].contains("omitted=17"))
    }

    @Test fun unclassifiedCallbackBurstHasBoundedRetention() {
        (1..100).forEach(journal::systemAdded)
        observe(1)
        assertTrue(lines.isEmpty())
        observe(100)
        assertEquals(1, lines.size)
        assertTrue(lines.single().contains("event=ADDED id=100"))
    }

    private fun observe(id: Int) = journal.observeWired(id, 1920, 1080, 59.94f)
}
