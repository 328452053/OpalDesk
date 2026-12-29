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
import io.github.lengsukq.opaldesk.input.BetaPeripheralLockClient
import io.github.lengsukq.opaldesk.input.MouseCrossing
import io.github.lengsukq.opaldesk.prefs.AppPrefs
import io.github.lengsukq.opaldesk.prefs.MousePointerPrefs
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.writeDesktopGrant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

/** Window-local unless the user opts this mouse into daemon monitoring for this wired session. */
internal object MouseCrossingController {
    data class State(
        val selectedId: Int? = null,
        val displayId: Int? = null,
        val side: MonitorSide = MonitorSide.RIGHT,
        val layout: DisplayPairLayout = DisplayPairLayout.DEFAULT,
        val global: GlobalMouseCrossingSession.Mode = GlobalMouseCrossingSession.Mode.WINDOW,
        val positionCursor: Boolean = false,
        val failed: Boolean = false,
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

    fun diagnosticSummary(context: Context): String {
        val external = ExternalTrackpadBridge.sessionFlow.value
        if (!external.isPhysicalActive || external.isWirelessDisplay || external.isRemoteCastDisplay) return ""
        val selection = state.value
        val routing = BetaPeripheralLockClient.state.value
        val phase = when {
            selection.failed -> "failed"
            selection.selectedId == null -> "off"
            selection.displayId == null -> "verifying"
            else -> "active"
        }
        return "external=${external.displayId} crossing=$phase selectedId=${selection.selectedId ?: "-"}" +
            " verifiedDisplay=${selection.displayId ?: "-"} defaultTarget=${AppPrefs.getMouseTarget(context)}" +
            " precision=${MousePointerPrefs.config.value.precision} nativeRouting=${routing.enabled}" +
            " globalBinding=${routing.global} rescue=${ExternalInputRescue.session.value != null}" +
            " side=${selection.layout.side}"
    }

    fun setSide(side: MonitorSide) {
        setLayout(state.value.layout.withSide(side))
    }

    fun setLayout(layout: DisplayPairLayout) {
        mutable.value = mutable.value.copy(side = layout.side, layout = layout)
        active?.apply {
            cancelDwell()
            policy = MouseCrossingPolicy(layout.side, layout)
            if (state.value.global.requested) configureGlobal(true)
        }
    }

    fun setGlobalEnabled(enabled: Boolean) {
        active?.configureGlobal(enabled)
    }

    fun setPositionCursor(enabled: Boolean) {
        active?.configureGlobal(enable = true, positionCursor = enabled)
    }

    fun select(context: Context, device: InputDevice) {
        stop()
        val grant = DesktopSessionCoordinator.commandGrant()
        val ext = ExternalTrackpadBridge.ownershipFlow.value
        if (grant == null || !eligible(device) || !ext.session.isPhysicalActive
            || ext.session.isWirelessDisplay || ext.session.isRemoteCastDisplay) {
            mutable.value = mutable.value.copy(failed = true)
            OpalLogStore.i("DisplayDiag", "wired_mouse_crossing phase=selection_rejected " +
                "deviceId=${device.id} external=${ext.session.displayId} hasGrant=${grant != null}")
            return
        }
        val session = Session(context.applicationContext, grant, ext.epoch, ext.session.displayId, device.id, device.descriptor)
        active = session
        mutable.value = State(device.id, side = state.value.side, layout = state.value.layout)
        OpalLogStore.i("DisplayDiag", "wired_mouse_crossing phase=selected deviceId=${device.id} " +
            "external=${ext.session.displayId} src=0x${device.sources.toString(16)}")
        if (!session.start()) stop(failed = true)
    }

    fun stop(failed: Boolean = false) {
        val session = active ?: return
        active = null
        mutable.value = State(side = state.value.side, layout = state.value.layout, failed = failed)
        OpalLogStore.i("DisplayDiag", "wired_mouse_crossing phase=${if (failed) "failed" else "stopped"} " +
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
        val id: Int, val descriptor: String,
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
        @Volatile private var gestureEpoch = 0L
        var policy = MouseCrossingPolicy(state.value.side, state.value.layout)

        private fun valid(): Boolean {
            val status = BridgeClient.statusFlow.value
            val lock = BetaPeripheralLockClient.state.value
            return active === this && epoch == ExternalTrackpadBridge.currentSessionEpoch()
                && DesktopSessionCoordinator.isCurrent(grant)
                && DesktopSessionCoordinator.current() == DesktopSessionMode.WIRED
                && status.connected && !status.hostScreenOff && !status.restartRequired
                && !MousePointerPrefs.config.value.precision && ExternalInputRescue.session.value == null
                && !lock.global && !lock.pending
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
            try {
                input.registerInputDeviceListener(this, BridgeClient.mainHandler)
                displays.registerDisplayListener(this, BridgeClient.mainHandler)
            } catch (_: RuntimeException) { return false }
            observer = CoroutineScope(Dispatchers.Main.immediate).launch {
                merge(ExternalTrackpadBridge.ownershipFlow, BridgeClient.statusFlow, BridgeClient.remoteStatusFlow,
                    BetaPeripheralLockClient.state, MousePointerPrefs.config, ExternalInputRescue.session).collect {
                    if (active === this@Session && !valid()) stop()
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
                cancelDwell()
                previous.set(updated.x, updated.y)
                if (global.mode.requested) configureGlobal(true)
            }
        }

        fun configureGlobal(enable: Boolean, positionCursor: Boolean? = null) {
            if (pending || !valid()) return
            if (positionCursor != null && !global.requestPositioning(positionCursor)) return
            cancelDwell()
            globalTask?.let { BridgeClient.mainHandler.removeCallbacks(it) }
            val replacing = !global.mode.windowHover
            val token = global.begin(enable)
            mutable.value = state.value.copy(global = global.mode, positionCursor = global.positionCursor)
            if (positionCursor != null) {
                checkGlobal(token, start = false, updatePosition = true)
                return
            }
            if (!replacing && enable) {
                checkGlobal(token, start = true)
                return
            }
            // Stop the old geometry first. Wait for any in-flight display association
            // before reading back the lease or restarting after a layout drag.
            BridgeClient.desktopControlExec.execute {
                if (active !== this || token != global.generation) return@execute
                globalTransaction(MouseCrossing.GLOBAL_STOP)
                schedule(token, 260L) {
                    if (enable) checkGlobal(token, start = true) else resumeWindow(token, false)
                }
            }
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

        private fun checkGlobal(token: Long, start: Boolean, updatePosition: Boolean = false) {
            val positionCursor = (start || updatePosition) && global.positionCursor
            val layout = if (start) DisplayPairLayoutPolicy.resolve(
                hostSize.x, hostSize.y, outerSize.x, outerSize.y, state.value.layout,
            ) else null
            BridgeClient.desktopControlExec.execute {
                if (active !== this || token != global.generation) return@execute
                val command = when {
                    updatePosition -> MouseCrossing.GLOBAL_POSITION
                    start -> MouseCrossing.GLOBAL_START
                    else -> MouseCrossing.GLOBAL_STATUS
                }
                val display = if (valid()) globalTransaction(command, layout, positionCursor) else -1
                if (display != 0 && display != external) {
                    globalTransaction(MouseCrossing.GLOBAL_STOP)
                    schedule(token, 260L) { resumeWindow(token, true) }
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

        private fun resumeWindow(token: Long, unavailable: Boolean) {
            if (!global.resumeWindow(token, unavailable)) return
            mutable.value = state.value.copy(global = global.mode, positionCursor = global.positionCursor)
            // The daemon may have crossed while our own windows were not receiving input.
            send(MouseCrossing.VERIFY)
        }

        private fun globalTransaction(
            command: Int, layout: DisplayPairGeometry? = null, positionCursor: Boolean = false,
        ): Int {
            if (!DesktopSessionCoordinator.isCurrent(grant)) return -1
            return BridgeClient.transact(grant.daemon, BridgeProtocol.Tx.MOUSE_CROSSING_GLOBAL, false, { p ->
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
                    // Keep the original start parcel unless the user explicitly opted in.
                    if (positionCursor) p.writeInt(1)
                } else if (command == MouseCrossing.GLOBAL_POSITION) {
                    p.writeInt(if (positionCursor) 1 else 0)
                }
            }) { if (it.dataAvail() >= 4) it.readInt() - 1 else -1 } ?: -1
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
        private fun send(source: Int, expected: Int? = null) {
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
                    if ((target != 0 && target != external) || (expected != null && target != expected))
                        return@post stop(failed = true)
                    if (source >= 0) {
                        // Android updates associatedDisplayId asynchronously. Do not show success until readback.
                        BridgeClient.mainHandler.postDelayed({
                            if (active === this) send(MouseCrossing.VERIFY, expected)
                        }, 260L)
                    } else {
                        mutable.value = state.value.copy(displayId = target)
                        pending = false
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
