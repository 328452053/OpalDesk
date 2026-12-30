package io.github.lengsukq.opaldesk.compositor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import io.github.lengsukq.opaldesk.prefs.CanvasWorkspaceCodec
import io.github.lengsukq.opaldesk.prefs.WorkspaceSnapshot
import io.github.lengsukq.opaldesk.ui.OpalPalette

/** Portable geometry only. No document titles, pixel captures, catalog queries or live window operations. */
internal class SavedCanvasDiagram private constructor(val tiles: CanvasMinimapTiles, val view: Rect?) {
    companion object {
        fun from(snapshot: WorkspaceSnapshot): SavedCanvasDiagram? {
            val saved = snapshot.canvas ?: return null
            val allowed = snapshot.windows.mapTo(hashSetOf()) { it.geometryMemoryKey }
            val clean = CanvasWorkspaceCodec.sanitize(saved, allowed, snapshot.focusKey) ?: return null
            val byKey = clean.tiles.associateBy { it.key }
            val tiles = CanvasMinimapTiles.from(clean.zOrder.mapNotNull { key -> byKey[key]?.let {
                CanvasTile(it.key, it.centerX, it.centerY, it.width, it.height)
            } })
            if (tiles.bounds == null) return null
            val view = clean.viewportAspect?.let { aspect ->
                val viewport = CanvasViewport(0f, 0f, aspect * 1000f, 1000f)
                CanvasMinimapProjection.visibleWorld(
                    CanvasCamera(clean.camera.centerX, clean.camera.centerY, clean.camera.zoom), viewport)
            }
            return SavedCanvasDiagram(tiles, view)
        }
    }
}

@Composable
internal fun SavedCanvasLayoutDiagram(snapshot: WorkspaceSnapshot) {
    val model = remember(snapshot) { SavedCanvasDiagram.from(snapshot) }
    val accent = OpalPalette.AccentBlue
    val secondary = OpalPalette.AccentCyan
    val outline = OpalPalette.TextSecondary
    val border = OpalPalette.BorderSubtle
    val shape = RoundedCornerShape(7.dp)
    Canvas(Modifier.size(48.dp, 36.dp).clip(shape).background(OpalPalette.WindowCanvasBg.copy(alpha = .55f))
        .border(.6.dp, border, shape).padding(3.dp)) {
        val board = model?.tiles?.bounds ?: return@Canvas
        val map = CanvasMinimapProjection.fit(model.view ?: board, board, size, 1.dp.toPx()) ?: return@Canvas
        val radius = CornerRadius(1.dp.toPx())
        model.tiles.entries.forEachIndexed { i, tile ->
            val start = map.toMap(tile.bounds.topLeft)
            val end = map.toMap(tile.bounds.bottomRight)
            val rect = Size(end.x - start.x, end.y - start.y)
            val ink = if (i == model.tiles.entries.lastIndex) accent else secondary
            drawRoundRect(ink.copy(alpha = .44f), start, rect, radius)
            drawRoundRect(ink, start, rect, radius, style = Stroke(.6.dp.toPx()))
        }
        model.view?.let {
            val a = map.toMap(it.topLeft)
            val b = map.toMap(it.bottomRight)
            drawRect(outline.copy(alpha = .85f), a, Size(b.x - a.x, b.y - a.y), style = Stroke(.7.dp.toPx()))
        }
    }
}
