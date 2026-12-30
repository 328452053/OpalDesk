package io.github.lengsukq.opaldesk.compositor

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.prefs.ProfileConfigStore
import io.github.lengsukq.opaldesk.protocol.CompositorScene
import io.github.lengsukq.opaldesk.protocol.WindowRect
import io.github.lengsukq.opaldesk.ui.*

/** Temporary projections leave the underlying preset, VD sizes and saved order intact. */
internal data class PaneBrowse(
    val scope: MultitaskSlotScope, val members: List<MultitaskCellIdentity>,
    val panorama: Boolean, val enlarged: Int?,
) {
    fun project(current: MultitaskSlotScope, base: MultitaskLayout?, scene: CompositorScene, density: Float): MultitaskLayout? {
        if (base == null || scope != current || members.any { !it.stillIn(scene) } ||
            scene.visibleWindows.any { it.isFullscreen } || members.map { it.id }.toSet() != base.order.toSet()) return null
        val top = base.workspaceTop
        val bar = WindowRect(0, top, base.toolbar.right, top + (44 * density).toInt())
        val ids = members.map { it.id }
        val area = WindowRect(0, bar.bottom, bar.right, base.canvasBottom)
        val frames = browseFrames(ids, area, enlarged, (48 * density).toInt()) ?: return null
        val main = enlarged ?: ids.first()
        return MultitaskLayout(bar, frames.getValue(main), frames, listOf(main) + (ids - main),
            0, 1, false, mainCapacity = 1, canvasBottom = area.bottom)
    }
}

internal fun browseFrames(ids: List<Int>, area: WindowRect, focus: Int?, edge: Int): Map<Int, WindowRect>? {
    if (ids.size !in 2..3 || ids.distinct().size != ids.size || area.width < 6 || area.height < 2) return null
    val result = mutableMapOf<Int, WindowRect>()
    if (focus == null) {
        val mid = area.left + area.width * 2 / 3
        result[ids.first()] = area.copy(right = mid)
        val side = area.copy(left = mid)
        val y = area.top + area.height / 2
        result[ids[1]] = if (ids.size == 2) side else side.copy(bottom = y)
        if (ids.size == 3) result[ids.last()] = side.copy(top = y)
    } else {
        val index = ids.indexOf(focus)
        if (index < 0) return null
        val width = edge.coerceIn(1, area.width / 5)
        val left = if (index > 0) ids[index - 1] else if (ids.size == 3) ids.last() else null
        val right = ids.getOrNull(index + 1) ?: ids.first().takeIf { ids.size == 3 }
        if (left != null) result[left] = area.copy(right = area.left + width)
        if (right != null) result[right] = area.copy(left = area.right - width)
        result[focus] = area.copy(left = area.left + if (left == null) 0 else width,
            right = area.right - if (right == null) 0 else width)
    }
    return result
}

@Composable
internal fun BrowseChoices(ui: WorkspaceUiState, zh: Boolean, dismiss: () -> Unit) {
    val state = ui.multitask
    val scene by BridgeClient.sceneFlow.collectAsState()
    val profile by ProfileConfigStore.stateFlow.collectAsState()
    val layout = state.currentLayout ?: return
    val windows = layout.order.mapNotNull { id -> scene.visibleWindows.singleOrNull { it.windowId == id } }
    if (windows.size !in 2..3 || windows.size != layout.order.size || state.interacting || state.launchInProgress) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (panorama in listOf(false, true)) {
            val label = if (panorama) (if (zh) "全景浏览" else "Panorama") else (if (zh) "连排浏览" else "Ribbon")
            Box(Modifier.weight(1f).desktopMenuGlass(OpalShapes.card, 3.dp).desktopMotionClick {
                state.browsing = PaneBrowse(MultitaskSlotScope(state.modeGeneration, profile, scene),
                    windows.map(::MultitaskCellIdentity), panorama, if (panorama) null else layout.primary)
                state.splitToolsOpen = false
                dismiss()
            }.heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
                OpalText(label, color = OpalPalette.AccentBlue, fontSize = 13.sp)
            }
        }
    }
}

@Composable
internal fun BrowseControls(ui: WorkspaceUiState, layout: MultitaskLayout, scene: CompositorScene, zh: Boolean) {
    val browse = ui.multitask.browsing ?: return
    val main = layout.primary ?: return
    fun select(id: Int) {
        if (ui.multitask.browsing !== browse || !ui.multitaskRequested) return
        val fresh = BridgeClient.sceneFlow.value
        if (!browse.members.all { it.stillIn(fresh) }) return
        if (browse.panorama && browse.enlarged != null) {
            ui.multitask.browsing = browse.copy(enlarged = null)
        } else {
            val window = fresh.visibleWindows.singleOrNull { it.windowId == id } ?: return
            ui.multitask.browsing = browse.copy(enlarged = id)
            WorkspaceWindowActions.focus(ui, window)
        }
    }
    Row(Modifier.multitaskSlot(layout.toolbar).multitaskBarGlass(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly) {
        OpalText(if (zh) "还原布局" else "Restore layout", Modifier.desktopMotionClick { ui.multitask.browsing = null }
            .padding(10.dp), color = OpalPalette.AccentBlue, fontSize = 13.sp)
        if (browse.panorama) OpalText(if (browse.enlarged == null) (if (zh) "放大主窗" else "Enlarge")
            else (if (zh) "显示全部" else "Show all"), Modifier.desktopMotionClick { select(main) }.padding(10.dp),
            color = OpalPalette.AccentBlue, fontSize = 13.sp)
    }
    for ((id, slot) in layout.slots) if (id != main) {
        val title = scene.windows.firstOrNull { it.windowId == id }?.title.orEmpty()
        val restore = browse.panorama && browse.enlarged != null
        val label = if (restore) (if (zh) "显示全部" else "Show all") else title
        Box(Modifier.multitaskSlot(slot).semantics { contentDescription = label }
            .pointerInput(browse, id) {
                var dx = 0f
                detectHorizontalDragGestures(onDragStart = { dx = 0f }, onDragEnd = {
                    if ((if (slot.left == 0) dx else -dx) > 20.dp.toPx()) select(id)
                }) { change, amount -> change.consume(); dx += amount }
            }.desktopMotionClick { select(id) }, contentAlignment = Alignment.Center) {
            if (browse.enlarged != null) OpalText(if (slot.left == 0) "›" else "‹",
                Modifier.desktopMenuGlass(OpalShapes.capsule, 2.dp).padding(8.dp), fontSize = 18.sp)
        }
    }
}
