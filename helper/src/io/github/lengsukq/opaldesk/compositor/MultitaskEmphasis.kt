package io.github.lengsukq.opaldesk.compositor

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.protocol.CompositorScene
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.protocol.WindowRect
import io.github.lengsukq.opaldesk.ui.*
import kotlin.math.roundToInt

/** Visual-only loupe: the original layout is still the only source for VD fitting, saves and command ownership. */
internal class MultitaskEmphasis private constructor(
    private val original: MultitaskLayout, val scope: MultitaskSlotScope,
    private val members: List<MultitaskCellIdentity>, val focused: Int, private val visual: MultitaskLayout,
) {
    fun render(current: MultitaskSlotScope, layout: MultitaskLayout?, scene: CompositorScene): MultitaskLayout? =
        visual.takeIf { current == scope && layout == original && scene.soleMultitaskFocus()?.let {
            it.windowId == focused && enlargesContent(it, original.slots.getValue(focused), visual.slots.getValue(focused))
        } == true && scene.visibleWindows.none { it.isFullscreen } && members.all { it.stillIn(scene) } }

    companion object {
        private const val STRIP_CONTENT_DP = 76f
        private const val DIVIDER_DP = 44f
        private const val MIN_CONTENT_AREA_RATIO = 1.10

        private fun enlargesContent(window: CompositorWindow, before: WindowRect, after: WindowRect): Boolean {
            if (window.contentWidth <= 0 || window.contentHeight <= 0) return false
            fun fittedArea(frame: WindowRect): Long {
                val (w, h) = MultitaskLayoutPolicy.contentFit(window.contentWidth, window.contentHeight, frame.width, frame.height)
                return w.toLong() * h
            }
            return fittedArea(after) > fittedArea(before) * MIN_CONTENT_AREA_RATIO
        }

        fun capture(scope: MultitaskSlotScope, layout: MultitaskLayout, scene: CompositorScene,
            focus: Int, density: Float): MultitaskEmphasis? {
            val source = layout.slots[focus] ?: return null
            val window = scene.soleMultitaskFocus()?.takeIf { it.windowId == focus } ?: return null
            if (!density.isFinite() || density <= 0 || !layout.isMain(focus) ||
                layout.split != null || layout.temporaryDivider != null || scene.visibleWindows.any { it.isFullscreen } ||
                layout.order.toSet() != scene.visibleWindows.map { it.windowId }.toSet()) return null
            val other = layout.order.filter { it != focus && it in layout.slots }
            if (other.isEmpty()) return null
            val body = WindowRect(0, layout.toolbar.bottom, layout.toolbar.right, layout.canvasBottom)
            val divider = (DIVIDER_DP * density).roundToInt().coerceAtLeast(1)
            val strip = (STRIP_CONTENT_DP * density).roundToInt().coerceAtLeast(divider)
            val width = body.width - divider - strip
            if (width < 260 * density || body.height < divider * other.size) return null
            // Keep focus on its original side when two panes are neighbours.
            val atLeft = source.left + source.width / 2 <= body.left + body.width / 2
            val main = if (atLeft) body.copy(right = body.left + width) else body.copy(left = body.right - width)
            if (!enlargesContent(window, source, main)) return null
            val handle = if (atLeft) body.copy(left = main.right, right = main.right + divider)
                else body.copy(left = main.left - divider, right = main.left)
            val band = if (atLeft) body.copy(left = handle.right) else body.copy(right = handle.left)
            val slots = linkedMapOf(focus to main)
            other.forEachIndexed { i, id -> slots[id] = band.copy(top = band.top + band.height * i / other.size,
                bottom = band.top + band.height * (i + 1) / other.size) }
            val view = layout.copy(main = main, focusedMainId = focus, slots = slots, newAppRail = null,
                emptyMains = emptyList(), temporaryDivider = handle)
            return MultitaskEmphasis(layout, scope, scene.visibleWindows.map(::MultitaskCellIdentity), focus, view)
        }
    }
}

@Composable
internal fun MultitaskEmphasisReturn(layout: MultitaskLayout, restore: () -> Unit) {
    val divider = layout.temporaryDivider ?: return
    val zh = LocalConfiguration.current.locales[0].language == "zh"
    val label = if (zh) "还原布局" else "Restore layout"
    val hint = if (zh) "还原布局，或按 Esc" else "Restore layout or press Esc"
    // Tapping a strip is a return command, not an input into the shrunken app underneath.
    for ((id, area) in layout.slots) if (id != layout.primary) {
        Box(Modifier.multitaskSlot(area).clipToBounds()
            .semantics { contentDescription = label; role = Role.Button }.desktopMotionClick(onClick = restore))
    }
    Box(Modifier.multitaskSlot(divider).clipToBounds().workspaceGlass(OpalShapes.compact)
        .semantics { contentDescription = hint; role = Role.Button }.desktopMotionClick(onClick = restore),
        contentAlignment = Alignment.Center) {
        OpalText(if (zh) "还原" else "↔", color = OpalPalette.AccentBlue, fontSize = 12.sp)
    }
}
