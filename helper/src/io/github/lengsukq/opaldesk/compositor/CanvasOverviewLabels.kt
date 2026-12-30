package io.github.lengsukq.opaldesk.compositor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.ui.OpalPalette
import io.github.lengsukq.opaldesk.ui.packStringResource as stringResource
import kotlin.math.roundToInt

private data class BoardLabel(val key: String, val display: String, val app: InstalledAppEntry?)

/** A read-only overlay: only publicly identified catalog entries get a name/icon. Never show task titles. */
@Composable
internal fun CanvasOverviewLabels(windows: List<CompositorWindow>, catalog: List<InstalledAppEntry>,
    state: CanvasSessionState, viewport: CanvasViewport) {
    val byKey = remember(catalog) { catalog.filter { !it.isSecondaryProfile && !it.isPinnedShortcut }.associateBy { it.appKey } }
    val labels = windows.mapIndexed { index, w ->
        val app = byKey[w.appKey]?.takeIf { w.userId == 0 && !w.isPinnedShortcut }
        val fallback = stringResource(R.string.canvas_window_number, index + 1)
        BoardLabel(WorkspaceSnapshotPolicy.key(w), app?.label?.takeIf { it.isNotBlank() }?.take(24) ?: fallback, app)
    }
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val textColor = OpalPalette.TextPrimary
    val background = OpalPalette.BgElevated.copy(alpha = .94f)
    val style = TextStyle(color = textColor, fontWeight = FontWeight.Medium, fontSize = 11.sp)
    val measured = remember(labels, density, measurer, style) {
        val limit = Constraints(maxWidth = with(density) { 80.dp.roundToPx() })
        labels.map { measurer.measure(it.display, style, overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = limit) }
    }
    // Use only already-warm icons; arriving in overview should not load applications or launch background jobs.
    val icons = remember(labels, LocalAppCatalogRevision.current) {
        labels.map { it.app?.let { app -> AppCatalogRepository.getCachedIcon(app.pkg, app.userId, app.shortcutId) } }
    }
    // Geometry and occlusion relationships change with the board, not on camera animation frames.
    val placements = remember(labels, state.tiles) { labels.map { state.tiles[it.key] } }
    val occluders = remember(placements) { placements.mapIndexed { i, tile ->
        ((i + 1) until placements.size).filter { j ->
            tile != null && placements[j]?.overlaps(tile) == true
        }.toIntArray()
    } }
    val description = remember(labels) { labels.joinToString(", ") { it.display } }
    Canvas(Modifier.fillMaxSize().zIndex(1.1f).semantics { contentDescription = description }) {
        val pad = 3.dp.toPx()
        val iconSize = 11.dp.roundToPx()
        val camera = state.camera
        val screen = Rect(0f, 0f, size.width, size.height)
        for (idx in placements.indices) {
            val tile = placements[idx] ?: continue
            val rect = CanvasGeometry.screenRect(tile, camera, viewport)
            val text = measured[idx]
            val width = pad * 3 + iconSize + text.size.width
            val height = maxOf(iconSize, text.size.height) + pad * 2
            if (rect.width < width + 2 * pad || rect.height < height + 2 * pad) continue
            val start = Offset(rect.left + pad, rect.top + pad)
            val box = Rect(start, Size(width, height))
            if (!box.overlaps(screen)) continue
            // An obscured window must not put its label on the content of its front neighbour.
            if (occluders[idx].any { above ->
                    placements[above]?.let { CanvasGeometry.screenRect(it, camera, viewport).overlaps(box) } == true
                }) continue
            drawRoundRect(background, start, box.size, CornerRadius(4.dp.toPx()))
            val at = start + Offset(pad, (height - iconSize) / 2f)
            val icon = icons[idx]
            if (icon != null) drawImage(icon, dstOffset = IntOffset(at.x.roundToInt(), at.y.roundToInt()),
                dstSize = IntSize(iconSize, iconSize))
            else drawRoundRect(textColor, at, Size(iconSize.toFloat(), iconSize.toFloat()),
                CornerRadius(2.dp.toPx()), style = Stroke(1.dp.toPx()))
            drawText(text, topLeft = start + Offset(pad * 2 + iconSize, (height - text.size.height) / 2f))
        }
    }
}
