package io.github.lengsukq.opaldesk.compositor

import android.view.KeyEvent
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.unit.dp
import io.github.lengsukq.opaldesk.prefs.StageRailPosition
import io.github.lengsukq.opaldesk.ui.ShortcutPressDecision
import io.github.lengsukq.opaldesk.ui.ShortcutPressPolicy
import kotlin.math.abs

/** Reject the transparent corners of a turned image, but keep the whole tile tappable.
 * Invert the actual Compose transform at DOWN only. Clipping still belongs to the scroll viewport. */
internal fun LayoutCoordinates.stagePreviewAt(point: Offset): Rect? {
    if (!isAttached) return null
    val local = localPositionOf(findRootCoordinates(), point)
    if (!(local.x >= 0f && local.x < size.width && local.y >= 0f && local.y < size.height)) return null
    return boundsInRoot()
}

/** Only the visible preview at DOWN owns a drag. Never promote a swipe crossing into it later. */
internal class StageTilePress(
    private val down: Offset, preview: Rect?, touchSlop: Float, private val mouse: Boolean, mouseSlop: Float,
    private val edge: StageRailPosition? = null,
) {
    private val canDrag = preview?.contains(down) == true
    private val slop = if (mouse) minOf(touchSlop, mouseSlop) else touchSlop

    fun classify(point: Offset, pressed: Boolean, consumed: Boolean, multiple: Boolean): ShortcutPressDecision {
        val delta = point - down
        val distance = delta.getDistance()
        if (edge != null && !mouse && pressed && distance >= slop && distance > 0 && !canClaimTouch(delta, edge)) {
            // Yield to rail scrolling before Foundation's Main pass; never promote this gesture later.
            return ShortcutPressDecision.CANCEL
        }
        val result = ShortcutPressPolicy.classify(pressed, consumed, distance, slop, canDrag, multiple)
        // Foundation claims an axis-aligned swipe on the exact slop boundary. Do not lose
        // the preview's first drag event to its scroll parent when a MOVE lands on that pixel.
        return if (result == ShortcutPressDecision.WAIT && canDrag && distance >= slop && distance > 0f)
            ShortcutPressDecision.DRAG else result
    }
    private fun canClaimTouch(delta: Offset, edge: StageRailPosition): Boolean {
        val inward = when (edge) {
            StageRailPosition.TOP -> delta.y
            StageRailPosition.BOTTOM -> -delta.y
            StageRailPosition.LEFT -> delta.x
            StageRailPosition.RIGHT -> -delta.x
            StageRailPosition.AUTO -> return false
        }
        val along = if (edge == StageRailPosition.TOP || edge == StageRailPosition.BOTTOM) delta.x else delta.y
        return canDrag && inward > abs(along)
    }
}

internal sealed interface StageRailDrop {
    data object Merge : StageRailDrop
    data class Reorder(val targetId: Int) : StageRailDrop
}

/** Positions and hit areas are all in root pixels, even on a padded external display. */
internal fun stageRailDrop(
    sourceId: Int, point: Offset, canvas: Rect, rail: StageRailPlan, bounds: Rect, margin: Float,
    targets: Map<Int, Rect>, groups: StageTaskGroups,
): StageRailDrop? {
    fun eligible(id: Int) = id != groups.activeId && groups.groups.any { it.id == id && it.hasMembers }
    if (!canvas.contains(point) || bounds.isEmpty || !eligible(sourceId)) return null
    val inward = when {
        rail.bottom -> point.y < bounds.top - margin
        rail.horizontal -> point.y > bounds.bottom + margin
        rail.right -> point.x < bounds.left - margin
        else -> point.x > bounds.right + margin
    }
    if (inward) return StageRailDrop.Merge
    if (!bounds.contains(point)) return null
    val target = targets.entries.firstOrNull { (id, area) ->
        id != sourceId && id != StageTaskGroups.NEW_GROUP_TARGET && area.contains(point) && eligible(id)
    } ?: return null
    return StageRailDrop.Reorder(target.key)
}

/**
 * One recognizer per tile. Before a preview drag is claimed, the scrollable parent gets
 * every MOVE; in particular even a cross-axis flick on the caption cannot reorder an app.
 */
@Composable
internal fun Modifier.stageTileGesture(
    id: Int, enabled: Boolean, editable: Boolean, edge: StageRailPosition, activeId: Int, slotRevision: Long?,
    canvas: Rect, scroll: ScrollState,
    origin: () -> Offset, previewAt: (Offset) -> Rect?, onTap: () -> Unit, onMenu: (Offset) -> Unit,
    onDrag: (Offset?) -> Unit, onDrop: (Offset) -> Unit, onMove: (Int) -> Unit,
): Modifier {
    if (!enabled) return this
    val canEdit by rememberUpdatedState(editable)
    val tap by rememberUpdatedState(onTap)
    val menu by rememberUpdatedState(onMenu)
    val drag by rememberUpdatedState(onDrag)
    val drop by rememberUpdatedState(onDrop)
    val move by rememberUpdatedState(onMove)
    return onPreviewKeyEvent { event ->
        val key = event.nativeKeyEvent
        val editor = key.keyCode == KeyEvent.KEYCODE_MENU || key.keyCode == KeyEvent.KEYCODE_F10 && key.isShiftPressed
        val activate = key.keyCode == KeyEvent.KEYCODE_ENTER || key.keyCode == KeyEvent.KEYCODE_SPACE ||
            key.keyCode == KeyEvent.KEYCODE_DPAD_CENTER
        val horizontal = edge == StageRailPosition.TOP || edge == StageRailPosition.BOTTOM
        val direction = if (!key.isAltPressed) 0 else when (key.keyCode) {
            if (horizontal) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_UP -> -1
            if (horizontal) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_DOWN -> 1
            else -> 0
        }
        if (key.action == KeyEvent.ACTION_UP && !key.isCanceled) {
            if (editor && canEdit) menu(origin()) else if (activate) tap() else if (direction != 0 && canEdit) move(direction)
        }
        activate || canEdit && (editor || direction != 0)
    }.pointerInput(id, edge, activeId, slotRevision, canvas, scroll) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = true)
            if (scroll.isScrollInProgress || currentEvent.changes.size != 1) return@awaitEachGesture
            val buttons = currentEvent.buttons
            val start = origin() + down.position
            if (buttons.isSecondaryPressed && !canEdit) return@awaitEachGesture
            if (buttons.isSecondaryPressed) {
                down.consume()
                menu(start)
                return@awaitEachGesture
            }
            if (buttons.isTertiaryPressed || buttons.isBackPressed || buttons.isForwardPressed) return@awaitEachGesture
            val press = StageTilePress(start, if (canEdit) previewAt(start) else null, viewConfiguration.touchSlop, down.type == PointerType.Mouse, 4.dp.toPx(), edge)
            val initialScroll = scroll.value
            var point = start
            val decision = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id }
                        ?: return@withTimeoutOrNull ShortcutPressDecision.CANCEL
                    if (event.type == PointerEventType.Scroll || scroll.isScrollInProgress || scroll.value != initialScroll)
                        return@withTimeoutOrNull ShortcutPressDecision.CANCEL
                    point = origin() + change.position
                    val next = press.classify(point, change.pressed, change.isConsumed, event.changes.size != 1)
                    if (next != ShortcutPressDecision.WAIT) {
                        if (next == ShortcutPressDecision.DRAG || next == ShortcutPressDecision.TAP) change.consume()
                        return@withTimeoutOrNull next
                    }
                    // Foundation can claim the same move after this child in the Main pass.
                    if (awaitPointerEvent(PointerEventPass.Final).changes.any { it.isConsumed })
                        return@withTimeoutOrNull ShortcutPressDecision.CANCEL
                }
                @Suppress("UNREACHABLE_CODE")
                ShortcutPressDecision.CANCEL
            }
            if (decision == ShortcutPressDecision.TAP) {
                tap()
                return@awaitEachGesture
            }
            if (!canEdit) return@awaitEachGesture
            val heldToSort = decision == null && !scroll.isScrollInProgress && scroll.value == initialScroll &&
                currentEvent.changes.singleOrNull()?.let { it.id == down.id && it.pressed && !it.isConsumed } == true
            if (decision != ShortcutPressDecision.DRAG && !heldToSort) return@awaitEachGesture
            var moving = !heldToSort
            try {
                if (moving) drag(point)
                while (true) {
                    val event = awaitPointerEvent(if (heldToSort) PointerEventPass.Initial else PointerEventPass.Main)
                    val change = event.changes.singleOrNull() ?: break
                    if (!canEdit || change.id != down.id || change.isConsumed || event.type == PointerEventType.Scroll ||
                        scroll.isScrollInProgress || scroll.value != initialScroll) break
                    point = origin() + change.position
                    change.consume()
                    if (!change.pressed) {
                        if (event.type == PointerEventType.Release) {
                            if (moving) drop(point) else menu(point)
                        }
                        break
                    }
                    if (!moving && (point - start).getDistance() >= viewConfiguration.touchSlop) moving = true
                    if (moving) drag(point)
                }
            } finally {
                if (moving) drag(null)
            }
        }
    }
}
