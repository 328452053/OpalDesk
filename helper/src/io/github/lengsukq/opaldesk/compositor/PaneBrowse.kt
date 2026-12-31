package io.github.lengsukq.opaldesk.compositor

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
    val ratio: Int = 66,
    val widths: Map<Int, Int> = emptyMap(),
    val vertical: Boolean = false,
    val pin: FixedArea? = null,
    val motion: RibbonMotion = RibbonMotion(),
) {
    val ribbon get() = !panorama && pin == null

    fun project(current: MultitaskSlotScope, base: MultitaskLayout?, scene: CompositorScene, density: Float): MultitaskLayout? {
        if (base == null || scope != current || members.any { !it.stillIn(scene) } ||
            scene.visibleWindows.any { it.isFullscreen } || members.map { it.id }.toSet() != base.order.toSet()) return null
        val top = base.workspaceTop
        val bar = WindowRect(0, top, base.toolbar.right, top + (44 * density).toInt())
        val ids = members.map { it.id }
        val area = WindowRect(0, bar.bottom, bar.right, base.canvasBottom)
        if (area.height < 64 * density || area.width < 64 * density || ids.size < 2) return null
        val main = enlarged ?: ids.first()
        if (main !in ids) return null
        if (pin != null) return pin.project(bar, area, main, ids, density)
        val frames = if (ribbon) ribbonSlots(ids, area, main, widths, vertical)
            else browseFrames(ids.take(3), area, enlarged, (48 * density).toInt(), ratio) ?: return null
        return MultitaskLayout(bar, frames.getValue(main), frames, listOf(main) + (ids - main),
            0, 1, false, mainCapacity = 1, canvasBottom = area.bottom)
    }
}

internal fun browseFrames(ids: List<Int>, area: WindowRect, focus: Int?, edge: Int, ratio: Int = 66): Map<Int, WindowRect>? {
    if (ids.size !in 2..3 || ids.distinct().size != ids.size || area.width < 6 || area.height < 2) return null
    val result = mutableMapOf<Int, WindowRect>()
    if (focus == null) {
        val mid = area.left + area.width * ratio.coerceIn(30, 75) / 100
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
    val context = LocalContext.current
    if (windows.size < 2 || windows.size != layout.order.size || state.interacting || state.launchInProgress) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val primary = windows.firstOrNull { it.windowId == layout.primary }
        if (primary != null && primary.isLive && primary.taskVerified) {
            Box(Modifier.weight(1f).desktopMenuGlass(OpalShapes.card, 3.dp).desktopMotionClick {
                val scope = MultitaskSlotScope(state.modeGeneration, profile, scene)
                val next = fixedBrowse(scope, layout, scene, primary) ?: return@desktopMotionClick
                state.browsing = next
                state.splitToolsOpen = false
                dismiss()
            }.heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
                OpalText(if (zh) "固定画面" else "Pin picture", color = OpalPalette.AccentBlue, fontSize = 13.sp)
            }
        }
        for (panorama in listOf(false, true)) {
            val label = if (panorama) (if (zh) "全景浏览" else "Panorama") else (if (zh) "连排浏览" else "Ribbon")
            Box(Modifier.weight(1f).desktopMenuGlass(OpalShapes.card, 3.dp).desktopMotionClick {
                val next = PaneBrowse(MultitaskSlotScope(state.modeGeneration, profile, scene),
                    windows.map(::MultitaskCellIdentity), panorama, if (panorama) null else layout.primary)
                state.browsing = if (panorama) loadPanorama(context, next, scene) else next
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
    val context = LocalContext.current
    val ids = browse.members.map { it.id }
    val density = LocalDensity.current.density
    fun current(): Boolean {
        val fresh = BridgeClient.sceneFlow.value
        return ui.multitask.browsing === browse && ui.multitaskRequested && !ui.memory.switching &&
            browse.scope == MultitaskSlotScope(ui.multitask.modeGeneration, ProfileConfigStore.stateFlow.value, fresh) &&
            browse.members.all { it.stillIn(fresh) } && !fresh.resourceProtected
    }
    fun update(next: PaneBrowse, focus: Int? = null) {
        if (!current()) return
        ui.multitask.browsing = next
        if (next.panorama) savePanorama(context, next, scene)
        if (focus == null) return
        val window = scene.visibleWindows.singleOrNull { it.windowId == focus } ?: return
        WorkspaceWindowActions.focus(ui, window) {
            ui.multitask.browsing === next && next.members.all { it.stillIn(BridgeClient.sceneFlow.value) }
        }
    }
    fun select(id: Int) {
        if (browse.panorama && browse.enlarged != null) update(browse.copy(enlarged = null))
        else update(browse.copy(enlarged = id), id)
    }
    if (browse.ribbon) RibbonSettle(browse, layout, ::select)
    val pin = browse.pin
    if (pin != null) {
        FixedAreaControls(browse, layout, scene, zh, ::update) { ui.multitask.browsing = null }
        return
    }
    for ((id, slot) in layout.slots) if (id != main) {
        val title = scene.windows.firstOrNull { it.windowId == id }?.title.orEmpty()
        val restore = browse.panorama && browse.enlarged != null
        val label = if (restore) (if (zh) "显示全部" else "Show all") else title
        val edge = if (browse.vertical) slot.top < layout.main.top else slot.left < layout.main.left
        val align = if (!browse.ribbon) Alignment.Center else if (browse.vertical) {
            if (edge) Alignment.BottomCenter else Alignment.TopCenter
        } else if (edge) Alignment.CenterEnd else Alignment.CenterStart
        Box(Modifier.ribbonShift(browse).multitaskSlot(slot).semantics { contentDescription = label }
            .pointerInput(browse, id) {
                var dx = 0f
                detectHorizontalDragGestures(onDragStart = { dx = 0f }, onDragEnd = {
                    if ((if (edge) dx else -dx) > 20.dp.toPx()) select(id)
                }) { change, amount -> change.consume(); dx += amount }
            }.desktopMotionClick { select(id) }, contentAlignment = align) {
            if (browse.enlarged != null) {
                val arrow = if (browse.vertical) (if (edge) "⌃" else "⌄") else if (edge) "›" else "‹"
                Row(Modifier.desktopMenuGlass(OpalShapes.capsule, 2.dp).padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    val window = scene.visibleWindows.firstOrNull { it.windowId == id }
                    if (window != null && browse.ribbon) {
                        val icon = rememberCatalogAppIcon(window.pkg, window.userId, window.profileType, window.shortcutId)
                        if (icon != null) androidx.compose.foundation.Image(icon, title, Modifier.size(20.dp))
                    }
                    OpalText(arrow, fontSize = 18.sp)
                }
            }
        }
    }
    if (browse.panorama && browse.enlarged == null) {
        val x = layout.main.right
        val slop = (12 * density).toInt()
        val handle = WindowRect(x - slop, layout.main.top, x + slop, layout.main.bottom)
        Box(Modifier.multitaskSlot(handle).pointerInput(browse) {
            var dx = 0f
            detectHorizontalDragGestures(onDragStart = { dx = 0f }, onDragEnd = {
                update(browse.copy(ratio = (browse.ratio + 100 * dx / layout.toolbar.width).toInt().coerceIn(30, 75)))
            }) { change, amount -> change.consume(); dx += amount }
        }, contentAlignment = Alignment.Center) {
            OpalText("↔", Modifier.desktopMenuGlass(OpalShapes.capsule, 2.dp).padding(vertical = 12.dp))
        }
        if (layout.slots.size == 3) {
            val upper = layout.slots.getValue(ids[1])
            val divider = upper.copy(top = upper.bottom - slop, bottom = upper.bottom + slop)
            Box(Modifier.multitaskSlot(divider).pointerInput(browse) {
                var dy = 0f
                detectDragGestures(onDragStart = { dy = 0f }, onDragEnd = {
                    if (kotlin.math.abs(dy) > 24.dp.toPx()) select(if (dy > 0) ids[1] else ids[2])
                }) { change, delta -> change.consume(); dy += delta.y }
            }, contentAlignment = Alignment.Center) { OpalText("↕", Modifier.desktopMenuGlass(OpalShapes.capsule, 1.dp)) }
        }
    }
    Row(Modifier.multitaskSlot(layout.toolbar).multitaskBarGlass().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically) {
        BrowseButton(if (zh) "还原布局" else "Restore") { ui.multitask.browsing = null }
        if (browse.panorama) {
            BrowseButton(if (browse.enlarged == null) (if (zh) "放大主窗" else "Enlarge")
                else (if (zh) "显示全部" else "Show all")) { select(main) }
            val index = ids.indexOf(main)
            for ((i, other) in ids.withIndex()) {
                if (i == index) continue
                val name = scene.windows.firstOrNull { it.windowId == other }?.title ?: continue
                BrowseButton(if (zh) "换为 $name" else "Swap with $name") {
                    val reordered = browse.members.toMutableList()
                    java.util.Collections.swap(reordered, index, i)
                    update(browse.copy(members = reordered, enlarged = browse.enlarged?.let { other }), other)
                }
            }
        } else {
            val index = ids.indexOf(main)
            val span = browse.widths[main] ?: 82
            BrowseButton("‹") { select(ids[(index + ids.size - 1) % ids.size]) }
            OpalText("${index + 1}/${ids.size}", fontSize = 12.sp)
            BrowseButton("›") { select(ids[(index + 1) % ids.size]) }
            fun resize(next: Int) = update(browse.copy(widths = browse.widths + (main to next.coerceIn(35, 94))))
            BrowseButton("−") { resize(span - 5) }
            OpalText("$span%", fontSize = 12.sp)
            BrowseButton("＋") { resize(span + 5) }
            BrowseButton(if (browse.vertical) (if (zh) "左右连排" else "Horizontal") else (if (zh) "上下连排" else "Vertical")) {
                update(browse.copy(vertical = !browse.vertical))
            }
            OpalText(if (zh) "三指滑动切窗" else "Swipe with three fingers", fontSize = 12.sp)
        }
    }
}

@Composable
internal fun BrowseButton(title: String, click: () -> Unit) {
    OpalText(title, Modifier.desktopMotionClick(onClick = click).padding(12.dp), fontSize = 13.sp,
        maxLines = 1, color = OpalPalette.AccentBlue)
}

private fun panoramaKeys(browse: PaneBrowse, scene: CompositorScene): List<String>? {
    val keys = browse.members.map { member ->
        val w = scene.visibleWindows.singleOrNull { it.windowId == member.id && it.taskVerified } ?: return null
        java.util.UUID.nameUUIDFromBytes(WorkspaceSnapshotPolicy.key(w).toByteArray()).toString()
    }
    return keys.takeIf { it.distinct().size == it.size }
}

private fun savePanorama(context: android.content.Context, browse: PaneBrowse, scene: CompositorScene) {
    val keys = panoramaKeys(browse, scene) ?: return
    val key = "${browse.scope.slot}.${keys.size.coerceAtMost(3)}"
    val focus = browse.members.indexOfFirst { it.id == browse.enlarged }
    context.getSharedPreferences("panorama", 0).edit().putString(key, keys.joinToString(","))
        .putInt("$key.focus", focus).putInt("$key.ratio", browse.ratio).apply()
}

private fun loadPanorama(context: android.content.Context, browse: PaneBrowse, scene: CompositorScene): PaneBrowse {
    val keys = panoramaKeys(browse, scene) ?: return browse
    val key = "${browse.scope.slot}.${keys.size.coerceAtMost(3)}"
    val prefs = context.getSharedPreferences("panorama", 0)
    val order = prefs.getString(key, null)?.split(',') ?: return browse
    if (order.size != keys.size || order.toSet() != keys.toSet()) return browse
    val members = order.map { browse.members[keys.indexOf(it)] }
    return browse.copy(members = members, ratio = prefs.getInt("$key.ratio", 66).coerceIn(30, 75),
        enlarged = members.take(3).getOrNull(prefs.getInt("$key.focus", -1))?.id)
}
