package io.github.lengsukq.opaldesk.compositor

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CanvasContentProjectionTest {
    private val full = Rect(0f, 0f, 1f, 1f)

    @Test fun nativeSourceDoesNotNeedASecondLayer() {
        assertFalse(CanvasContentProjection.requiresSourceLayer(full, cropped = false, editing = false))
    }

    @Test fun editorAndCommittedCropAlwaysKeepTheirOwnTransform() {
        assertTrue(CanvasContentProjection.requiresSourceLayer(full, cropped = true, editing = false))
        assertTrue(CanvasContentProjection.requiresSourceLayer(full, cropped = false, editing = true))
    }

    @Test fun centeredAndEvenSubpixelMarginsMustBeExcluded() {
        val letterboxed = CanvasCropSourceBounds.fitted(1600f, 900f, 1f, true)
        assertTrue(CanvasContentProjection.requiresSourceLayer(letterboxed, false, false))
        assertTrue(CanvasContentProjection.requiresSourceLayer(Rect(.000001f, 0f, 1f, 1f), false, false))
    }
}
