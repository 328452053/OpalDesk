package io.github.lengsukq.opaldesk.input

import org.junit.Assert.*
import org.junit.Test

class InputQueuePressureTest {
    @Test fun boundedAggregateOnlyOneNoticePerThirtySecondsAndQuietWhenHealthy() {
        var time = 0L; val lines = mutableListOf<String>()
        val meter = InputQueuePressure("fixture", { time }, lines::add)
        repeat(1000) { meter.drained(3, 1, 0, 9, 40) }
        assertTrue(lines.isEmpty())
        time = 30_001
        meter.drained(1, 0, 1, 2, 65)
        assertEquals(1, lines.size)
        assertTrue(lines.single().contains("merged=2000 dropped=1 peakDepth=9 waitP95MsUpper=64 waitMaxMs=65"))
        time *= 2
        meter.drained(1, 1, 0, 1, 0)
        assertEquals(1, lines.size)
    }
}
