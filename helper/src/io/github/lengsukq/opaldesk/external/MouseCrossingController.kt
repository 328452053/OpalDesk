package io.github.lengsukq.opaldesk.external

import android.content.Context
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.Window
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.DesktopRenderGrant
import io.github.lengsukq.opaldesk.DesktopSessionCoordinator
import io.github.lengsukq.opaldesk.DesktopSessionMode
import io.github.lengsukq.opaldesk.diagnostics.OpalLogStore
import io.github.lengsukq.opaldesk.external.MouseTargetSelectionPolicy.Failure
import io.github.lengsukq.opaldesk.input.BetaPeripheralLockClient
import io.github.lengsukq.opaldesk.input.MouseCrossing
import io.github.lengsukq.opaldesk.prefs.AppPrefs
import io.github.lengsukq.opaldesk.prefs.MousePointerPrefs
import io.github.lengsukq.opaldesk.prefs.MouseCrossingPrefs
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.writeDesktopGrant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

/** A single lease for manual window crossing or automatic global crossing with a window fallback. */
internal object MouseCrossingController {
    data class State(
        val selectedId: Int? = null,
        val displayId: Int? = null,
        val global: GlobalMouseCrossingSession.Mode = GlobalMouseCrossingSession.Mode.WINDOW,
        val failure: Failure? = null,
    )

    private val mutable = MutableStateFlow(State())
    val state = mutable.asStateFlow()
    @Volatile private var active: Session? = null

    fun eligible(device: InputDevice): Boolean {
        if (device.id <= 0 || device.descriptor.isBlank()) return false
        val axes = if (device.supportsSource(InputDevice.SOURCE_JOYSTICK)) MouseCrossing.Axes().apply {
            for (range in device.motionRanges) add(range.source, range.axis, range.min, range.max)
        } else null
        return MouseCrossing.dedicated(device.name, device.sources, device.keyboardType,
            device.isVirtual, device.isExternal, axes)
    }

    internal fun isWiredPhysical(ext: ExternalDesktopSession): Boolean =
        ext.isPhysicalActive && !ext.isWirelessDisplay && !ext.isRemoteCastDisplay

    internal fun routingSignals(): Flow<Any?> = merge(
        ExternalTrackpadBridge.ownershipFlow, DesktopSessionCoordinator.phase, BridgeClient.statusFlow,
        BridgeClient.remoteStatusFlow, BetaPeripheralLockClient.state, MousePointerPrefs.config,
        ExternalInputRescue.session,
    )

    fun diagnosticSummary(context: Context): String {
        val external = ExternalTrackpadBridge.sessionFlow.value
        if (!isWiredPhysical(external)) return ""
        val selection = state.value
        val routing = BetaPeripheralLockClient.state.value
        val phase = when {
            selection.failure != null -> "failed"
            selection.selectedId == null -> "off"
            selection.displayId == null -> "verifying"
            else -> "active"
        }
        return "external=${external.displayId} crossing=$phase selectedId=${selection.selectedId ?: "-"}" +
            " verifiedDisplay=${selection.displayId ?: "-"} defaultTarget=${AppPrefs.getMouseTarget(context)}" +
            " precision=${MousePointerPrefs.config.value.precision} nativeRouting=${routing.enabled}" +
            " globalBinding=${routing.global} rescue=${ExternalInputRescue.session.value != null}" +
            " side=${MouseCrossingPrefs.pair.value.layout.side}"
    }

    internal fun conflict(): Boolean {
        val lock = BetaPeripheralLockClient.state.value
        return MousePointerPrefs.config.value.precision || ExternalInputRescue.session.value != null ||
            lock.global || lock.pending
    }

    internal fun canRoute(epoch: Long, grant: DesktopRenderGrant): Boolean {
        val status = BridgeClient.statusFlow.value
        return epoch == ExternalTrackpadBridge.currentSessionEpoch() && DesktopSessionCoordinator.isCurrent(grant)
            && DesktopSessionCoordinator.current() == DesktopSessionMode.WIRED
            && status.connected && !status.hostScreenOff && !status.restartRequired && !conflict()
    }

    fun automaticSelection(grant: DesktopRenderGrant, epoch: Long): Int? =
        active?.takeIf { it.automatic && it.grant === grant && it.epoch == epoch }?.id

    fun stopAutomatic() {
        if (active?.automatic == true) stop()
    }

    fun select(context: Context, device: InputDevice) {
        stop()
        val grant = DesktopSessionCoordinator.commandGrant()
        val ext = ExternalTrackpadBridge.ownershipFlow.value
        if (grant == null || !eligible(device) || !isWiredPhysical(ext.session)) {
            mutable.value = mutable.value.copy(failure = Failure.VERIFY)
            OpalLogStore.i("DisplayDiag", "wired_mouse_crossing phase=selection_rejected " +
                "deviceId=${device.id} external=${ext.session.displayId} hasGrant=${grant != null}")
            return
        }
        val session = Session(context.applicationContext, grant, ext.epoch, ext.session.displayId,
            device.id, device.descriptor, device.supportsSource(InputDevice.SOURCE_JOYSTICK))
        active = session
        mutable.value = State(device.id)
        OpalLogStore.i("DisplayDiag", "wired_mouse_crossing phase=selected deviceId=${device.id} " +
            "external=${ext.session.displayId} src=0x${device.sources.toString(16)}")
        if (!session.start()) stop(Failure.VERIFY)
    }

    fun stop(failure: Failure? = null) {
        val session = active
        active = null
        mutable.value = State(failure = failure)
        if (session == null) return
        OpalLogStore.i("DisplayDiag", "wired_mouse_crossing phase=${if (failure != null) "failed" else "stopped"} " +
            "deviceId=${session.id} external=${session.external}")
        session.close()
    }

    fun observe(window: Window?, event: MotionEvent) {
        val session = active ?: return
        if (event.deviceId != session.id || event.actionMasked != MotionEvent.ACTION_HOVER_MOVE
            || event.source != InputDevice.SOURCE_MOUSE || event.pointerCount != 1
            || event.getToolType(0) != MotionEvent.TOOL_TYPE_MOUSE || event.buttonState != 0) {
            session.cancelDwell()
            return
        }
        val view = window?.peekDecorView() ?: return session.cancelDwell()
        session.hover(view, event)
    }

    fun cancelDwell() { active?.cancelDwell() }

    private class Session(
        context: Context, val grant: DesktopRenderGrant, val epoch: Long, val external: Int,
        val id: Int, val descriptor: String, private val auxiliaryAxis: Boolean,
    ) : InputManager.InputDeviceListener, DisplayManager.DisplayListener {
        private val input = context.getSystemService(InputManager::class.java)
        private val displays = context.getSystemService(DisplayManager::class.java)
        private val hostSize = Point()
        private val outerSize = Point()
        private var observer: Job? = null
        private var dwell: Runnable? = null
        private var pending = true
        private val global = GlobalMouseCrossingSession(external)
        private var globalTask: Runnable? = null
        // Only the serialized control executor accesses this timestamp.
        private var lastGlobalProbeAt: Long? = null
        @Volatile private var gestureEpoch = 0L
        val automatic = MouseCrossingPrefs.automatic.value
        private var layout = DisplayPairLayout.DEFAULT
        private var policy = MouseCrossingPolicy(layout.side, layout)

        private fun valid() = active === this && automatic == MouseCrossingPrefs.automatic.value &&
            canRoute(epoch, grant)

        private fun refreshLayout(resized: Boolean = false) {
            val next = MouseCrossingPrefs.pair.value.restore(hostSize.x, hostSize.y, outerSize.x, outerSize.y)
            if (!resized && next == layout) return
            cancelDwell()
            layout = next
            policy = MouseCrossingPolicy(next.side, next)
            if (global.mode.requested) configureGlobal()
        }

        @Suppress("DEPRECATION")
        private fun size(displayId: Int, out: Point): Boolean {
            val display = displays?.getDisplay(displayId) ?: return false
            if (!display.isValid || display.state != android.view.Display.STATE_ON) return false
            display.getRealSize(out)
            return out.x > 0 && out.y > 0
        }

        fun start(): Boolean {
            if (!valid() || input == null || displays == null || !size(0, hostSize) || !size(external, outerSize)) return false
            refreshLayout()
            try {
                input.registerInputDeviceListener(this, BridgeClient.mainHandler)
                displays.registerDisplayListener(this, BridgeClient.mainHandler)
            } catch (_: RuntimeException) { return false }
            observer = CoroutineScope(Dispatchers.Main.immediate).launch {
                merge(routingSignals(), MouseCrossingPrefs.pair, MouseCrossingPrefs.automatic).collect {
                    if (active === this@Session) {
                        if (valid()) refreshLayout() else stop()
                    }
                }
            }
            send(MouseCrossing.VERIFY)
            return true
        }

        override fun onInputDeviceRemoved(deviceId: Int) { if (active === this && id == deviceId) stop() }
        override fun onInputDeviceAdded(deviceId: Int) {
            if (active === this && id != deviceId && input?.getInputDevice(deviceId)?.descriptor == descriptor) stop()
        }
        override fun onInputDeviceChanged(deviceId: Int) {
            if (active !== this || id != deviceId) return
            val live = input?.getInputDevice(id)
            if (live == null || live.descriptor != descriptor || !eligible(live)) stop()
        }
        override fun onDisplayAdded(displayId: Int) {
            if (active !== this) return
            cancelDwell()
            // Global mode uses the daemon's physical-display listener. An app virtual
            // display must not restart the reader or interrupt an in-flight handoff.
            if (!pending && global.mode.windowHover) send(MouseCrossing.VERIFY, state.value.displayId)
        }
        override fun onDisplayRemoved(displayId: Int) {
            if (active === this && (displayId == external || displayId == 0)) stop()
        }
        override fun onDisplayChanged(displayId: Int) {
            if (active !== this || displayId != 0 && displayId != external) return
            val updated = Point()
            if (!size(displayId, updated)) return stop()
            val previous = if (displayId == 0) hostSize else outerSize
            if (updated != previous) {
                previous.set(updated.x, updated.y)
                refreshLayout(resized = true)
            }
        }

        private fun configureGlobal() {
            if (!automatic || pending || !valid()) return
            cancelDwell()
            globalTask?.let { BridgeClient.mainHandler.removeCallbacks(it) }
            // Reconfigure this reader in place so rotation cannot forget held buttons.
            val token = global.begin()
            mutable.value = state.value.copy(global = global.mode)
            checkGlobal(token, start = true)
        }

        private fun schedule(token: Long, delay: Long, action: () -> Unit) {
            BridgeClient.mainHandler.post {
                if (active !== this || token != global.generation) return@post
                globalTask = Runnable {
                    if (active === this && token == global.generation) {
                        if (valid()) action() else stop()
                    }
                }.also { BridgeClient.mainHandler.postDelayed(it, delay) }
            }
        }

        private fun checkGlobal(token: Long, start: Boolean) {
            val geometry = if (start) DisplayPairLayoutPolicy.resolve(
                hostSize.x, hostSize.y, outerSize.x, outerSize.y, layout,
            ) else null
            BridgeClient.desktopControlExec.execute {
                if (active !== this || token != global.generation) return@execute
                val command = if (start) MouseCrossing.GLOBAL_START else MouseCrossing.GLOBAL_STATUS
                val display = if (valid()) globalTransaction(command, geometry) else null
                if (display == null || display != 0 && display != external) {
                    val stopped = globalTransaction(MouseCrossing.GLOBAL_STOP)
                    val delay = GlobalMouseCrossingSession.fallbackDelayMs(
                        SystemClock.elapsedRealtime(), lastGlobalProbeAt, stopped == -1 || display == -1,
                    )
                    schedule(token, delay) { resumeWindow(token) }
                    return@execute
                }
                BridgeClient.mainHandler.post {
                    if (active !== this || !global.acknowledge(token, display)) return@post
                    mutable.value = state.value.copy(global = global.mode, displayId = display)
                    // Only an active opt-in needs a heartbeat. No cursor samples cross Binder.
                    schedule(token, 1_500L) { checkGlobal(token, start = false) }
                }
            }
        }

        private fun resumeWindow(token: Long) {
            if (!global.resumeWindow(token)) return
            mutable.value = state.value.copy(global = global.mode)
            // The daemon may have crossed while our own windows were not receiving input.
            send(MouseCrossing.VERIFY)
        }

        private fun globalTransaction(
            command: Int, layout: DisplayPairGeometry? = null,
        ): Int? {
            if (!DesktopSessionCoordinator.isCurrent(grant)) return null
            val bundledSha = BridgeClient.expectedDaemonSha256()
            fun current() = DesktopSessionCoordinator.isCurrent(grant) &&
                BridgeClient.isCurrentBinderFast(grant.daemon)
            if (!GlobalMouseCrossingSession.canProbe(current(), BridgeClient.statusFlow.value, bundledSha)) return null
            // Check the service itself, not stale status from another renderer/daemon.
            val confirmed = BridgeClient.refreshStatus()
            if (!GlobalMouseCrossingSession.canProbe(current(), confirmed, bundledSha)) return null
            return try {
                BridgeClient.transact(grant.daemon, BridgeProtocol.Tx.MOUSE_CROSSING_GLOBAL, false, { p ->
                    p.writeDesktopGrant(grant)
                    p.writeInt(command)
                    p.writeInt(external)
                    p.writeInt(id)
                    p.writeString(descriptor)
                    if (layout != null) {
                        p.writeInt(layout.side.ordinal)
                        p.writeInt(layout.hostRect.width)
                        p.writeInt(layout.hostRect.height)
                        p.writeInt(layout.externalRect.width)
                        p.writeInt(layout.externalRect.height)
                        p.writeInt(layout.effectiveOffsetPx)
                    }
                }) { if (it.dataAvail() >= 4) it.readInt() - 1 else null }
            } finally {
                // START can spend time admitting the device before creating the lease.
                if (command != MouseCrossing.GLOBAL_STOP) lastGlobalProbeAt = SystemClock.elapsedRealtime()
            }
        }

        fun cancelDwell() {
            gestureEpoch++
            dwell?.let { BridgeClient.mainHandler.removeCallbacks(it) }
            dwell = null
            policy.cancel()
        }

        fun hover(view: View, event: MotionEvent) {
            if (pending || !global.mode.windowHover) return
            val source = state.value.displayId ?: return
            if (view.display?.displayId != source) return cancelDwell()
            val bounds = if (source == 0) hostSize else outerSize
            val other = if (source == 0) outerSize else hostSize
            if (!policy.hover(source == 0, bounds.x, bounds.y, event.rawX, event.rawY, event.eventTime, other.x, other.y)) return
            dwell?.let { BridgeClient.mainHandler.removeCallbacks(it) }
            val task = Runnable {
                dwell = null
                if (active !== this || !view.isAttachedToWindow || !view.isShown || view.display?.displayId != source
                    || !policy.commit(SystemClock.uptimeMillis())) return@Runnable cancelDwell()
                if (!valid()) return@Runnable stop()
                send(source, if (source == 0) external else 0)
            }
            dwell = task
            BridgeClient.mainHandler.postDelayed(task, MouseCrossingPolicy.DWELL_MS)
        }

        /** Only a completed edge gesture reaches the serialized control channel, never individual samples. */
        private fun send(source: Int, expected: Int? = null, attempt: Int = 0) {
            pending = true
            val gesture = gestureEpoch
            BridgeClient.desktopControlExec.execute {
                if (active !== this || !valid()) {
                    BridgeClient.mainHandler.post { if (active === this) stop() }
                    return@execute
                }
                // A button press or a direction change while the control queue was busy cancels the transfer.
                if (source >= 0 && gesture != gestureEpoch) {
                    BridgeClient.mainHandler.post { if (active === this) pending = false }
                    return@execute
                }
                val target = transact(source)
                BridgeClient.mainHandler.post {
                    if (active !== this) return@post
                    if (!valid()) return@post stop()
                    if ((target != 0 && target != external) || (expected != null && target != expected)) {
                        // Retry only an initial, read-only verification, never movement or a failed transfer.
                        val delay = MouseTargetSelectionPolicy.verifyDelayMs(automatic, attempt)
                        if (source == MouseCrossing.VERIFY && state.value.displayId == null && delay != null) {
                            BridgeClient.mainHandler.postDelayed({
                                if (active === this) send(source, attempt = attempt + 1)
                            }, delay)
                            return@post
                        }
                        return@post stop(MouseTargetSelectionPolicy.verificationFailure(
                            firstProbe = automatic && source == MouseCrossing.VERIFY && state.value.displayId == null,
                            auxiliaryAxis = auxiliaryAxis,
                            localTarget = AppPrefs.mouseTargetFlow.value == AppPrefs.MOUSE_TARGET_LOCAL,
                        ))
                    }
                    if (source >= 0) {
                        // Android updates associatedDisplayId asynchronously. Do not show success until readback.
                        BridgeClient.mainHandler.postDelayed({
                            if (active === this) send(MouseCrossing.VERIFY, expected)
                        }, 260L)
                    } else {
                        mutable.value = state.value.copy(displayId = target)
                        pending = false
                        if (automatic && global.mode == GlobalMouseCrossingSession.Mode.WINDOW) configureGlobal()
                    }
                }
            }
        }

        private fun transact(source: Int): Int {
            if (!DesktopSessionCoordinator.isCurrent(grant)) return -1
            return BridgeClient.transact(grant.daemon, BridgeProtocol.Tx.MOUSE_CROSSING, false, { p ->
                p.writeDesktopGrant(grant)
                p.writeInt(external)
                p.writeInt(id)
                p.writeInt(source)
                p.writeString(descriptor)
            }) { if (it.dataAvail() >= 4) it.readInt() - 1 else -1 } ?: -1
        }

        fun close() {
            cancelDwell()
            globalTask?.let { BridgeClient.mainHandler.removeCallbacks(it) }
            observer?.cancel()
            runCatching { input?.unregisterInputDeviceListener(this) }
            runCatching { displays?.unregisterDisplayListener(this) }
            BridgeClient.desktopControlExec.execute { transact(MouseCrossing.CLEAR) }
        }
    }
}
