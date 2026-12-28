package io.github.lengsukq.opaldesk.external

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.view.Display
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Local ordering and Android connection events guard the interval before the daemon captures an identity. */
internal object ModeRequestTargets : DisplayManager.DisplayListener {
    data class Target(val id: Int, val request: Long, val display: Display?, val replay: SlotModeReplayGate.Ticket?)
    data class RequestReadback(val mode: OutputModeTarget, val outcome: Int? = null)
    private val gate = SlotModeReplayGate()
    private val _readbacks = MutableStateFlow<Map<Int, RequestReadback>>(emptyMap())
    val readbacks = _readbacks.asStateFlow()
    private val latest = ConcurrentHashMap<Int, Long>()
    private val next = AtomicLong()
    private var registered = false

    fun capture(context: Context?, handler: Handler, id: Int, version: SlotModeVersion,
        mode: OutputModeTarget, automatic: Boolean): Target? {
        val manager = context?.getSystemService(DisplayManager::class.java)
        if (id > 0 && !registered) {
            if (manager == null) return null
            manager.registerDisplayListener(this, handler)
            registered = true
        }
        val display = if (id > 0) manager?.getDisplay(id)?.takeIf { it.isValid } ?: return null else null
        val replay = if (id > 0) gate.begin(id, version, mode, automatic) ?: return null else null
        if (id > 0) _readbacks.value = _readbacks.value + (id to RequestReadback(mode))
        return Target(id, next.incrementAndGet(), display, replay).also { latest[id] = it.request }
    }

    fun current(target: Target) = latest[target.id] == target.request && target.display?.isValid != false &&
        (target.replay?.let(gate::current) != false)

    fun complete(target: Target, outcome: Int) {
        if (target.id <= 0 || !current(target)) return
        val entry = _readbacks.value[target.id] ?: return
        _readbacks.value = _readbacks.value + (target.id to entry.copy(outcome = outcome))
    }
    fun release(target: Target) { latest.remove(target.id, target.request) }
    private fun invalidate(id: Int) {
        latest.remove(id)
        gate.invalidate(id)
        _readbacks.value = _readbacks.value - id
    }

    override fun onDisplayAdded(id: Int) = invalidate(id)
    override fun onDisplayRemoved(id: Int) = invalidate(id)
    override fun onDisplayChanged(id: Int) = Unit
}
