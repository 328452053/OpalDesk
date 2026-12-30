package io.github.lengsukq.opaldesk.compositor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CanvasOutlineModelTest {
    private fun tile(key: String, x: Float) = CanvasTile(key, x, 0f, 100f, 100f)
    private val windows = listOf(tile("behind", 0f), tile("focus", 20f), tile("over", 50f),
        tile("touching", 120f), tile("distant", -800f)).associateBy { it.key }

    @Test fun onlyOccludingHigherWindowsAreProjected() {
        val model = requireNotNull(CanvasOutlineModel.create(windows.keys.toList(), windows, "focus"))
        assertEquals(listOf("over"), model.occluders.map { it.key })
        assertEquals("focus", model.tile.key)
        for (zoom in listOf(.25f, 1f, 4f)) {
            val viewport = CanvasViewport.of(1000, 1000)
            val camera = CanvasCamera(300f, 220f, zoom)
            val target = CanvasGeometry.screenRect(model.tile, camera, viewport)
            val above = listOf("over", "touching", "distant").filter {
                CanvasGeometry.screenRect(windows.getValue(it), camera, viewport).overlaps(target)
            }
            assertEquals(above, model.occluders.map { it.key })
        }
    }

    @Test fun topOrMissingWindowCannotClipAnUnrelatedOutline() {
        assertEquals(emptyList<CanvasTile>(), CanvasOutlineModel.create(listOf("focus"), windows, "focus")?.occluders)
        assertNull(CanvasOutlineModel.create(listOf("behind"), windows, "focus"))
        assertNull(CanvasOutlineModel.create(emptyList(), emptyMap(), null))
    }
}
