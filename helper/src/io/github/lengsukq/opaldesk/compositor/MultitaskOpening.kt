package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.protocol.CompositorScene
import io.github.lengsukq.opaldesk.protocol.CompositorWindow

/** Commands may not use the display-only focus fallback when focus is absent or ambiguous. */
internal fun CompositorScene.soleMultitaskFocus() = visibleWindows.singleOrNull { it.focused }

/** While the normal Surface is attaching, present only the exact new logical window in the requested empty pane. */
internal class PendingVacancyPane(private val request: MultitaskVacancy, private val allocated: CompositorWindow) {
    fun preview(scope: MultitaskSlotScope, base: MultitaskLayout?, stateOrder: List<Int>, page: Int,
        scene: CompositorScene, order: MixedCellOrder?): MixedCellOrder? {
        val focused = scene.soleMultitaskFocus() ?: return null
        if (focused.windowId != allocated.windowId || focused.appKey != allocated.appKey ||
            !request.canFinish(scope, base, stateOrder, page, scene, focused.windowId)) return null
        return request.orderAfter(order)
    }
}

/** OPEN_WINDOW allocates a session before a Surface gives it a display/task. Pin each native identity as it appears. */
internal class MultitaskOpening(allocated: CompositorWindow) {
    enum class Status { PENDING, READY, REVOKED }

    private var known = allocated
    var confirmed: CompositorWindow? = null
        private set
    private var revoked = false

    fun observe(scene: CompositorScene): Status {
        val live = scene.soleMultitaskFocus()
        if (revoked || live == null || live.isMinimized || live.windowId != known.windowId ||
            live.appKey != known.appKey || known.taskId > 0 && live.taskId != known.taskId ||
            known.displayId > 0 && live.displayId != known.displayId ||
            known.displayUniqueId.isNotEmpty() && live.displayUniqueId != known.displayUniqueId ||
            known.taskVerified && !live.taskVerified) {
            revoked = true
            confirmed = null
            return Status.REVOKED
        }
        known = live
        if (!live.isLive || !live.taskVerified || live.displayUniqueId.isBlank() ||
            !StageLaunchController.confirmed(scene, live.windowId, live.appKey))
            return Status.PENDING
        confirmed = live
        return Status.READY
    }
}
