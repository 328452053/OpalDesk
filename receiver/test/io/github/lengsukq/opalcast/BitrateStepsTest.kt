package io.github.lengsukq.opalcast

import io.github.lengsukq.opaldesk.window.BitrateSteps
import org.junit.Assert.*
import org.junit.Test

class BitrateStepsTest {
    @Test fun automaticAndPresetsHaveTheSameOrderedManualChoices() {
        val levels = BitrateSteps.choices(0)
        assertEquals(listOf(8000, 16000, 24000, 36000, 50000, 80000, 100000), levels)
        for (rate in levels) assertEquals(levels, BitrateSteps.choices(rate))
        assertTrue(BitrateSteps.INITIAL_MANUAL in levels)
    }

    @Test fun customValuesAreNotSilentlyRoundedOrSwitchedToAutomatic() {
        assertEquals("2.5 Mbps", BitrateSteps.label(2500))
        assertEquals("12.345 Mbps", BitrateSteps.label(12345))
        assertEquals("100 Mbps", BitrateSteps.label(100000))
        assertEquals(1, BitrateSteps.choices(12345).indexOf(12345))
    }
}
