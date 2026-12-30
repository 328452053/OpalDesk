package io.github.lengsukq.opaldesk.compositor

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.ui.geometry.Rect
import io.github.lengsukq.opaldesk.DesktopRenderGrant
import io.github.lengsukq.opaldesk.DesktopSessionCoordinator
import io.github.lengsukq.opaldesk.protocol.CompositorScene
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.protocol.WindowRect
import io.github.lengsukq.opaldesk.ui.DesktopMotion
import kotlinx.coroutines.withTimeoutOrNull

internal data class StageGhostKey(val id: Int, val pkg: String, val userId: Int, val shortcut: String) {
    constructor(w: CompositorWindow) : this(w.windowId, w.pkg, w.userId, w.shortcutId)

    // Park/wake may recreate the display or task; neither belongs to this logical identity.
    // In contrast, a removed/replaced window must lose its bitmap even mid-fade.
    inline fun resolve(window: CompositorWindow?, awaitsLive: Boolean,
                       incomingHandoff: (CompositorWindow) -> StageGhostHandoff): StageGhostHandoff {
        if (window == null || window.windowId != id || window.pkg != pkg ||
            window.userId != userId || window.shortcutId != shortcut) return StageGhostHandoff.LOST_WINDOW
        return if (awaitsLive) incomingHandoff(window) else StageGhostHandoff.WAIT
    }
}

internal data class StageWindowGhost(
    val key: StageGhostKey, val frame: WindowRect, val bitmap: Bitmap?, val thumbnail: Rect?, val incoming: Boolean,
    val profile: String, val released: Boolean = false,
)

internal enum class StageGhostHandoff { WAIT, CONFIRMED, STATIC_FALLBACK, LOST_WINDOW }

internal class StageGhostTransition(val owner: DesktopRenderGrant, val windows: List<StageWindowGhost>) {
    private var frameWatch: StageFrameWatch? = null
    private val requestedAt = SystemClock.uptimeMillis()
    private var committedAt: Long? = null
    val committed get() = committedAt != null

    fun confirmTransaction() {
        if (!DesktopSessionCoordinator.isCurrent(owner)) return
        committedAt = SystemClock.uptimeMillis()
        val incoming = windows.filter { it.incoming }.mapTo(mutableSetOf()) { it.key.id }
        if (incoming.isNotEmpty()) frameWatch = LiveWindowPreviewRegistry.watchStageFrames(owner.generation, incoming)
    }

    fun handoff(ghost: StageWindowGhost, window: CompositorWindow?, hasTarget: Boolean, now: Long): StageGhostHandoff =
        ghost.key.resolve(window, hasTarget && ghost.incoming) { incomingHandoff(ghost, it, now) }

    private fun incomingHandoff(ghost: StageWindowGhost, window: CompositorWindow, now: Long): StageGhostHandoff {
        if (now - (committedAt ?: requestedAt) >= DesktopMotion.SURFACE_HANDOFF_TIMEOUT_MS) {
            return StageGhostHandoff.STATIC_FALLBACK
        }
        if (!committed) return StageGhostHandoff.WAIT
        val watch = frameWatch ?: return StageGhostHandoff.WAIT
        return if (StageSwitchMotionPolicy.atTarget(window, ghost.frame) &&
            LiveWindowPreviewRegistry.hasStageFrame(watch, window, owner.generation))
            StageGhostHandoff.CONFIRMED else StageGhostHandoff.WAIT
    }

    fun release() {
        frameWatch?.let(LiveWindowPreviewRegistry::endStageWatch)
        frameWatch = null
    }

    companion object {
        private const val MAX_GHOSTS_PER_GROUP = 6

        suspend fun prepare(
            owner: DesktopRenderGrant, scene: CompositorScene, change: StageTransition, groups: StageTaskGroups,
            target: Int, frames: Map<Int, WindowRect>, anchors: Map<Int, Rect>, headerPx: Int, release: Rect? = null,
        ): StageGhostTransition? {
            val leaving = scene.visibleWindows.filter { it.windowId in change.minimize }
                .sortedByDescending { it.zOrder }.take(MAX_GHOSTS_PER_GROUP)
            val arriving = scene.windows.filter { it.windowId in change.restore }
                .sortedByDescending { it.zOrder }.take(MAX_GHOSTS_PER_GROUP)
            fun cached(window: CompositorWindow) =
                LiveWindowPreviewRegistry.stageMotionPreview(window.windowId, owner.generation)
            val budget = StageSwitchMotionPolicy.captureBudgetMs(true, scene.memoryPressure)
            if (budget > 0L && release == null) withTimeoutOrNull(budget) {
                // Leave the transaction unblocked if no promptly available frame exists.
                leaving.firstOrNull()?.let { LiveWindowPreviewRegistry.captureStageMotionPreview(it.windowId) }
            }
            if (!DesktopSessionCoordinator.isCurrent(owner)) return null
            val outgoing = leaving.asReversed().mapNotNull { window ->
                val group = groups.groups.firstOrNull { window.windowId in it.windows }
                val frame = StageSwitchMotionPolicy.contentRect(window.frame, headerPx)
                cached(window)?.takeIf {
                    StageSwitchMotionPolicy.snapshotOpacity(it.width, it.height, frame.width.toFloat(), frame.height.toFloat()) == 1f
                }?.let {
                    StageWindowGhost(StageGhostKey(window), window.frame, it,
                        anchors[group?.id], false, window.profileType)
                }
            }
            val incoming = arriving.asReversed().map { window ->
                StageWindowGhost(StageGhostKey(window), frames[window.windowId] ?: window.frame,
                    cached(window), release ?: anchors[target], true, window.profileType, release != null)
            }
            val ghosts = outgoing + incoming
            return if (ghosts.isEmpty()) null else StageGhostTransition(owner, ghosts)
        }
    }
}
