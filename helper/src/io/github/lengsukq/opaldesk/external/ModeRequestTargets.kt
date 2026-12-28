package io.github.lengsukq.opaldesk.external

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.view.Display
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** Local ordering and Android connection events guard the interval before the daemon captures an identity. */
internal object ModeRequestTargets : DisplayManager.DisplayListener {
    data class Target(val id: Int, val request: Long, val display: Display?)
    private val latest = ConcurrentHashMap<Int, Long>()
    private val next = AtomicLong()
    private var registered = false

    fun capture(context: Context?, handler: Handler, id: Int): Target? {
        val manager = context?.getSystemService(DisplayManager::class.java)
        if (id > 0 && !registered) {
            if (manager == null) return null
            manager.registerDisplayListener(this, handler)
            registered = true
        }
        val display = if (id > 0) manager?.getDisplay(id)?.takeIf { it.isValid } ?: return null else null
        return Target(id, next.incrementAndGet(), display).also { latest[id] = it.request }
    }

    fun current(target: Target) = latest[target.id] == target.request && target.display?.isValid != false
    fun release(target: Target) { latest.remove(target.id, target.request) }
    override fun onDisplayAdded(id: Int) { latest.remove(id) }
    override fun onDisplayRemoved(id: Int) { latest.remove(id) }
    override fun onDisplayChanged(id: Int) = Unit
}
