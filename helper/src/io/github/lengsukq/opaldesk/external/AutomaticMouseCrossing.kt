package io.github.lengsukq.opaldesk.external

import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.view.Display
import android.view.InputDevice
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.DesktopRenderGrant
import io.github.lengsukq.opaldesk.DesktopSessionCoordinator
import io.github.lengsukq.opaldesk.input.BetaPeripheralLockClient
import io.github.lengsukq.opaldesk.prefs.MouseCrossingPrefs
import io.github.lengsukq.opaldesk.prefs.MousePointerPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

/** Extends the existing single-device lease. No routing or hardware listener while Auto is off. */
internal object AutomaticMouseCrossing {
    enum class Availability { WAITING, CONFLICT, MULTIPLE_DISPLAYS, NO_MOUSE, CHOOSE, READY }
    private val mutable = MutableStateFlow(Availability.WAITING)
    val availability = mutable.asStateFlow()

    fun enable(context: Context) {
        if (!MouseCrossingPrefs.automatic.value) {
            MouseCrossingController.stop()
            MouseCrossingPrefs.setAutomatic(context, true)
            return
        }
        // A second tap retries a failed probe without interrupting a working selection.
        val state = MouseCrossingController.state.value
        if (state.selectedId != null && state.global != GlobalMouseCrossingSession.Mode.FALLBACK) return
        if (owner() == null || availability.value == Availability.MULTIPLE_DISPLAYS) return
        val mice = devices(context.getSystemService(InputManager::class.java))
        val id = MouseTargetSelectionPolicy.choose(mice.map { it.id }, state.selectedId) ?: return
        MouseCrossingController.select(context, mice.single { it.id == id })
    }

    fun devices(input: InputManager?): List<InputDevice> {
        if (input == null) return emptyList()
        val all = input.inputDeviceIds.toList().mapNotNull { input.getInputDevice(it) }
        return all.filter { mouse ->
            MouseCrossingController.eligible(mouse) && all.count { it.descriptor == mouse.descriptor } == 1
        }
    }

    fun start(context: Context, scope: CoroutineScope) {
        scope.launch {
            MouseCrossingPrefs.automatic.collectLatest { enabled ->
                if (!enabled) return@collectLatest
                try {
                    watch(context)
                } finally {
                    MouseCrossingController.stopAutomatic()
                    mutable.value = Availability.WAITING
                }
            }
        }
    }

    private data class Owner(val epoch: Long, val display: Int, val grant: DesktopRenderGrant)

    private fun owner(): Owner? {
        val current = ExternalTrackpadBridge.ownershipFlow.value
        val ext = current.session
        val grant = DesktopSessionCoordinator.commandGrant() ?: return null
        val ready = DesktopSessionCoordinator.rendererReady.value
        if (!ext.isPhysicalActive || ext.isRemoteCastDisplay || ext.isWirelessDisplay ||
            !MouseTargetSelectionPolicy.rendererMatches(grant, ext.displayId, ready?.grant, ready?.displayId) ||
            !MouseCrossingController.canRoute(current.epoch, grant)) return null
        return Owner(current.epoch, ext.displayId, grant)
    }

    private suspend fun watch(context: Context) {
        val input = context.getSystemService(InputManager::class.java)
        val displays = context.getSystemService(DisplayManager::class.java)
        val events = callbackFlow {
            val listener = object : InputManager.InputDeviceListener, DisplayManager.DisplayListener {
                override fun onInputDeviceAdded(id: Int) { trySend(Unit) }
                override fun onInputDeviceChanged(id: Int) { trySend(Unit) }
                override fun onInputDeviceRemoved(id: Int) { trySend(Unit) }
                override fun onDisplayAdded(id: Int) { trySend(Unit) }
                override fun onDisplayChanged(id: Int) { trySend(Unit) }
                override fun onDisplayRemoved(id: Int) { trySend(Unit) }
            }
            input?.registerInputDeviceListener(listener, BridgeClient.mainHandler)
            displays?.registerDisplayListener(listener, BridgeClient.mainHandler)
            trySend(Unit)
            awaitClose {
                input?.unregisterInputDeviceListener(listener)
                displays?.unregisterDisplayListener(listener)
            }
        }.conflate()

        fun awake(id: Int) = displays?.getDisplay(id)?.state == Display.STATE_ON
        // Status updates and our own pointer rebinding must not retrigger a failed probe.
        merge(ExternalTrackpadBridge.ownershipFlow, DesktopSessionCoordinator.phase,
            DesktopSessionCoordinator.leaseMode, DesktopSessionCoordinator.rendererReady,
            BridgeClient.statusFlow, BridgeClient.remoteStatusFlow,
            BetaPeripheralLockClient.state, MousePointerPrefs.config, ExternalInputRescue.session)
            .map { owner() to MouseCrossingController.conflict() }
            .distinctUntilChanged()
            .combine(events) { (session, conflict), _ ->
                val extra = session != null && displays?.displays?.any {
                    MouseTargetSelectionPolicy.otherWiredMonitor(session.display, it.displayId, it.isValid,
                        it.name, it.flags, WirelessDisplayHelper.queryDisplayTypeSafe(it))
                } == true
                val owner = session?.takeIf { !extra && awake(0) && awake(it.display) }
                val mice = if (owner == null) emptyList() else devices(input)
                mutable.value = when {
                    conflict -> Availability.CONFLICT
                    extra -> Availability.MULTIPLE_DISPLAYS
                    owner == null -> Availability.WAITING
                    mice.isEmpty() -> Availability.NO_MOUSE
                    mice.size > 1 -> Availability.CHOOSE
                    else -> Availability.READY
                }
                owner to mice.map { it.id to it.descriptor }
            }
            .distinctUntilChanged()
            .collectLatest { (session, choices) ->
                if (session == null) {
                    MouseCrossingController.stopAutomatic()
                    return@collectLatest
                }
                val selected = MouseCrossingController.automaticSelection(session.grant, session.epoch)
                val id = MouseTargetSelectionPolicy.choose(choices.map { it.first }, selected)
                if (id != null && id == selected) return@collectLatest
                MouseCrossingController.stopAutomatic()
                if (id == null) return@collectLatest
                // Wait for enumeration of sibling interfaces and the initial manual route.
                delay(180L)
                if (!MouseCrossingPrefs.automatic.value || owner() != session ||
                    MouseCrossingController.state.value.selectedId != null) return@collectLatest
                val live = devices(input).singleOrNull() ?: return@collectLatest
                if (live.id == id && live.descriptor == choices.single().second) {
                    MouseCrossingController.select(context, live)
                }
            }
    }
}
