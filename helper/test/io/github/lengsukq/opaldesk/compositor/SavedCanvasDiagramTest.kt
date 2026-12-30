package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.prefs.*
import org.junit.Assert.*
import org.junit.Test

class SavedCanvasDiagramTest {
    private val windows = listOf(SavedLayoutWindow("org.test.a"), SavedLayoutWindow("org.test.b"))
    private val keys = windows.map { it.geometryMemoryKey }
    private val tiles = listOf(SavedCanvasTile(keys[0], -400f, 30f, 800f, 400f),
        SavedCanvasTile(keys[1], 280f, 30f, 240f, 400f), SavedCanvasTile("unowned", 1f, 1f, 1f, 1f))
    private fun layout(canvas: SavedCanvasWorkspace?) = WorkspaceSnapshot(WorkspaceLaunchMode.CANVAS, windows, canvas = canvas)

    @Test fun overlappingTilesKeepTheirRelativeShapeAndSavedStackWithCameraWhenKnown() {
        val board = SavedCanvasWorkspace(tiles, keys.reversed(), SavedCanvasCamera(25f, 85f, 2f), viewportAspect = 2f)
        val model = requireNotNull(SavedCanvasDiagram.from(layout(board)))
        assertEquals(keys.reversed(), model.tiles.entries.map { it.key })
        val first = model.tiles.entries.last().bounds
        assertEquals(2f, first.width / first.height, .001f)
        assertEquals(-800f, first.left, .001f)
        assertEquals(280f, model.tiles.entries.first().bounds.center.x, .001f)
        val camera = requireNotNull(model.view)
        assertEquals(1000f, camera.width, .001f)
        assertEquals(500f, camera.height, .001f)
        assertEquals(25f, camera.center.x, .001f)
    }

    @Test fun emptyLegacyOrCorruptWindowsNeverDrawFakeFullScreenStacks() {
        assertNull(SavedCanvasDiagram.from(layout(null)))
        assertNull(SavedCanvasDiagram.from(layout(SavedCanvasWorkspace())))
        assertNull(SavedCanvasDiagram.from(layout(SavedCanvasWorkspace(tiles.map { it.copy(width = Float.NaN) }))))
        val old = requireNotNull(SavedCanvasDiagram.from(layout(SavedCanvasWorkspace(tiles))))
        assertEquals(2, old.tiles.entries.size)
        assertNull(old.view)
    }
}
