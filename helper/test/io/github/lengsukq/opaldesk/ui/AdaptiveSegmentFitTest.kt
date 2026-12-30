package io.github.lengsukq.opaldesk.ui

import org.junit.Assert.*
import org.junit.Test

class AdaptiveSegmentFitTest {
    @Test fun labelMeasurementKeepsShortOptionsSlidingButWrapsCrowdedLocalizedLabels() {
        assertTrue(SegmentFit.singleRow(320, 3, 55, 12f, 3f, 6f))
        assertFalse(SegmentFit.singleRow(320, 3, 100, 12f, 3f, 6f))
        assertTrue(SegmentFit.singleRow(780, 3, 130, 12f, 3f, 6f))
        assertFalse(SegmentFit.singleRow(200, 4, 70, 12f, 3f, 6f))
        assertFalse(SegmentFit.singleRow(15, 1, 70, 12f, 3f, 6f))
    }

    @Test fun densityDoesNotChangeLayoutChoiceForSameDpViewport() {
        for (scale in listOf(1, 2, 3)) {
            assertTrue(SegmentFit.singleRow(400 * scale, 3, 100 * scale, 12f * scale, 3f * scale, 6f * scale))
            assertFalse(SegmentFit.singleRow(300 * scale, 3, 110 * scale, 12f * scale, 3f * scale, 6f * scale))
        }
    }
}
