package io.github.lengsukq.opaldesk.compositor

import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import android.view.InputDevice
import android.view.MotionEvent
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.DesktopRenderGrant
import io.github.lengsukq.opaldesk.DesktopSessionCoordinator
import io.github.lengsukq.opaldesk.injectWindowMotionOnewayImpl
import io.github.lengsukq.opaldesk.input.FingerWheelHit
import io.github.lengsukq.opaldesk.input.FingerWheelProbe
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import kotlin.math.abs
import kotlin.math.exp

/**
 * Pure JVM-testable frame-rate-independent exponential ease-out accumulator for mouse wheel
 * smooth scrolling. Converts discrete mechanical wheel detents into silky 60–144Hz sub-steps
 * while passing high-resolution trackpad micro-deltas straight through with zero added latency.
 */
internal class SmoothScrollAccumulator(
    private val dampFactor: Float = APP_SCROLL_DAMP,
    private val tauMs: Float = DEFAULT_TAU_MS,
    private val maxPending: Float = MAX_PENDING_UNITS,
) {
    companion object {
        const val APP_SCROLL_DAMP = 0.55f
        const val MICRO_STEP_THRESHOLD = 0.35f
        const val DEFAULT_TAU_MS = 46f
        const val SETTLE_EPSILON = 0.012f
        const val MAX_PENDING_UNITS = 10f
    }

    var pendingH: Float = 0f
        private set
    var pendingV: Float = 0f
        private set

    val hasPending: Boolean
        get() = abs(pendingH) > 0f || abs(pendingV) > 0f

    /**
     * Returns `true` when the raw scroll delta looks like a fine-grained precision trackpad /
     * high-res wheel micro-step that should be forwarded immediately without smoothing delay.
     */
    fun isMicroStep(rawH: Float, rawV: Float): Boolean =
        !hasPending && abs(rawH) < MICRO_STEP_THRESHOLD && abs(rawV) < MICRO_STEP_THRESHOLD

    fun scaleAxis(raw: Float): Float =
        if (raw.isFinite()) raw * dampFactor else 0f

    fun enqueueRaw(rawH: Float, rawV: Float) {
        val dh = scaleAxis(rawH)
        val dv = scaleAxis(rawV)
        if (dh != 0f) {
            if (pendingH != 0f && (pendingH > 0f) != (dh > 0f)) pendingH = 0f
            pendingH = (pendingH + dh).coerceIn(-maxPending, maxPending)
        }
        if (dv != 0f) {
            if (pendingV != 0f && (pendingV > 0f) != (dv > 0f)) pendingV = 0f
            pendingV = (pendingV + dv).coerceIn(-maxPending, maxPending)
        }
    }

    fun stepFrame(dtMs: Float): Pair<Float, Float> {
        if (!hasPending) return 0f to 0f
        val clampedDt = dtMs.coerceIn(4f, 34f)
        val fraction = (1f - exp((-clampedDt / tauMs).toDouble()).toFloat()).coerceIn(0.08f, 0.75f)
        val stepH = consumeAxis(pendingH, fraction).also { pendingH -= it }
        val stepV = consumeAxis(pendingV, fraction).also { pendingV -= it }
        if (abs(pendingH) < 1e-5f) pendingH = 0f
        if (abs(pendingV) < 1e-5f) pendingV = 0f
        return stepH to stepV
    }

    private fun consumeAxis(remaining: Float, fraction: Float): Float {
        if (remaining == 0f) return 0f
        if (abs(remaining) <= SETTLE_EPSILON) return remaining
        return remaining * fraction
    }

    fun clear() {
        pendingH = 0f
        pendingV = 0f
    }
}

/**
 * Per-window VSync-driven smooth scroll dispatcher shared by both Compose `PointerEventType.Scroll`
 * and Android `onGenericMotionListener` `ACTION_SCROLL` paths.
 */
internal object WindowSmoothScrollDispatcher {
    private class Target(val window: CompositorWindow, val grant: DesktopRenderGrant, val device: Int,
                         val owner: WindowHoverInputState?, val focusedId: Int?, val receipt: WheelEndpointLifetimes.Ticket,
                         val tailEpoch: Long? = null, val sceneSeq: Long = -1L, val ticket: Any? = null) {
        fun same(other: Target) = grant === other.grant && device == other.device && owner === other.owner &&
            focusedId == other.focusedId && ticket === other.ticket && window.sameWheelFrame(other.window)

        fun live(): Boolean {
            if (!receipt.live() || !DesktopSessionCoordinator.isCurrent(grant)) return false
            val scene = BridgeClient.sceneFlow.value
            if (tailEpoch != null && (tailEpoch != FingerWheelProbe.epoch || scene.seq != sceneSeq)) return false
            return scene.focusedWindow?.windowId == focusedId &&
                scene.visibleWindows.any { window.sameWheelFrame(it) }
        }
    }

    private val frames = WindowWheelFrames<Target>(
        nanos = System::nanoTime,
        schedule = { frame ->
            val choreographer = Choreographer.getInstance()
            val callback = Choreographer.FrameCallback(frame)
            choreographer.postFrameCallback(callback)
            val cancel: () -> Unit = { choreographer.removeFrameCallback(callback) }
            cancel
        },
        same = Target::same, live = Target::live,
        send = { target, x, y, h, v, stillCurrent ->
            val now = SystemClock.uptimeMillis()
            BridgeClient.injectWindowMotionOnewayImpl(
                windowId = target.window.windowId, action = MotionEvent.ACTION_SCROLL,
                downTime = now, eventTime = now, source = InputDevice.SOURCE_MOUSE,
                buttonState = 0, actionButton = 0, hScroll = h, vScroll = v,
                pointerIds = intArrayOf(0), toolTypes = intArrayOf(MotionEvent.TOOL_TYPE_MOUSE),
                xs = floatArrayOf(x), ys = floatArrayOf(y), pressures = floatArrayOf(0f),
                stillCurrent = stillCurrent,
            )
        },
    )

    // Both callers are UI listeners: never defer an event into a new main-thread session.
    fun enqueue(window: CompositorWindow, device: Int, owner: WindowHoverInputState?,
                mappedX: Float, mappedY: Float, rawH: Float, rawV: Float) {
        if (Looper.myLooper() !== Looper.getMainLooper()) return
        val grant = DesktopSessionCoordinator.commandGrant() ?: return
        val scene = BridgeClient.sceneFlow.value
        val receipt = WindowWheelEndpoints.book.ticket(window.windowId, owner, device) ?: return
        val target = Target(window, grant, device, owner, scene.focusedWindow?.windowId, receipt)
        if (FingerWheelProbe.observing && device in -1..0 && owner != null && window.taskVerified &&
            window.taskId > 0 && window.displayUniqueId.isNotEmpty() && target.live()) {
            // Only the phone wheel's synchronous hit qualifies. Native, remote/async, and touch
            // swipe gestures never enter this branch. Real finger displacement has no wheel tail.
            frames.precise(window.windowId, target, mappedX, mappedY, rawH, rawV)
            FingerWheelProbe.report(Hit(target, mappedX, mappedY, scene.seq))
        } else if (!receipt.smooth) {
            frames.precise(window.windowId, target, mappedX, mappedY, rawH, rawV)
        } else frames.enqueue(window.windowId, target, mappedX, mappedY, rawH, rawV)
    }

    private class Hit(val target: Target, val x: Float, val y: Float, val seq: Long) : FingerWheelHit {
        override fun same(other: FingerWheelHit) = other is Hit && target.same(other.target) &&
            x == other.x && y == other.y && seq == other.seq

        override fun tail(h: Float, v: Float, epoch: Long): (() -> Unit)? {
            val ticket = Any()
            val bound = Target(target.window, target.grant, target.device, target.owner, target.focusedId,
                target.receipt, epoch, seq, ticket)
            if (!bound.live()) return null
            val id = target.window.windowId
            frames.enqueue(id, bound, x, y, h, v)
            return { frames.cancelIf(id) { it.ticket === ticket } }
        }
    }

    fun cancelWindow(windowId: Int) {
        WindowWheelEndpoints.book.interruptWindow(windowId)
        frames.cancel(windowId)
    }
    fun cancelOwner(windowId: Int, owner: WindowHoverInputState) {
        WindowWheelEndpoints.dispose(owner)
        frames.cancelIf(windowId) { it.owner === owner }
    }
    fun cancelDevice(device: Int) = frames.cancelTargets { it.device == device }
}

internal fun CompositorWindow.sameWheelFrame(other: CompositorWindow): Boolean =
    other.isLive && !other.isMinimized && windowId == other.windowId && pkg == other.pkg &&
        userId == other.userId && taskId == other.taskId && displayId == other.displayId &&
        displayUniqueId == other.displayUniqueId && surfaceGeneration == other.surfaceGeneration &&
        contentWidth == other.contentWidth && contentHeight == other.contentHeight &&
        frame == other.frame && presentation == other.presentation &&
        focused == other.focused && zOrder == other.zOrder
