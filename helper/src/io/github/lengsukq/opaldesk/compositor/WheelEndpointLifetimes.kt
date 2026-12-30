package io.github.lengsukq.opaldesk.compositor

import java.util.IdentityHashMap

/** Owned by the UI thread. Only immutable tickets and their volatile revocation flag reach the worker. */
internal class WheelEndpointLifetimes<O : Any> {
    class Epoch {
        @Volatile var live = true
            private set
        fun revoke() { live = false }
    }
    class Ticket(private val owner: Epoch, private val device: Epoch?, val smooth: Boolean = true) {
        fun live() = owner.live && device?.live != false
    }
    private class Owner(val id: Int, var epoch: Epoch = Epoch(), var lastDevice: Int? = null) {
        fun forDevice(id: Int): Epoch {
            if (lastDevice != null && lastDevice != id) { epoch.revoke(); epoch = Epoch() }
            lastDevice = id
            return epoch
        }
    }
    private val owners = IdentityHashMap<O, Owner>()
    private val devices = mutableMapOf<Int, Epoch>()
    private var changesBeforeSeed: MutableSet<Int>? = mutableSetOf()
    private var canObserve = true
    val ownerCount get() = owners.size

    fun attach(id: Int, o: O) {
        owners.put(o, Owner(id))?.epoch?.revoke()
    }
    fun dispose(o: O) { owners.remove(o)?.epoch?.revoke() }
    fun interruptWindow(id: Int) {
        for (entry in owners.values) if (entry.id == id) {
            entry.epoch.revoke(); entry.epoch = Epoch()
        }
    }
    fun deviceChanged(id: Int, present: Boolean) {
        if (id <= 0) return
        changesBeforeSeed?.add(id)
        devices.remove(id)?.revoke()
        if (present) devices[id] = Epoch()
    }
    fun seed(connected: IntArray) {
        val changed = changesBeforeSeed ?: return
        // Events the framework delivered after registration supersede the asynchronous initial read.
        val initial = connected.filterTo(mutableSetOf()) { it > 0 }
        for (id in devices.keys.toList()) if (id !in initial && id !in changed) devices.remove(id)?.revoke()
        for (id in initial) if (id !in changed) devices.getOrPut(id, ::Epoch)
        changesBeforeSeed = null
    }
    fun stopDevices() {
        devices.values.forEach { it.revoke() }; devices.clear()
        changesBeforeSeed = mutableSetOf()
        canObserve = true
    }
    fun monitorUnavailable() {
        devices.values.forEach { it.revoke() }; devices.clear()
        changesBeforeSeed = null; canObserve = false
    }
    fun ticket(id: Int, o: O?, device: Int): Ticket? {
        val owner = owners[o]?.takeIf { it.id == id } ?: return null
        if (device <= 0) return Ticket(owner.forDevice(device), null)
        // On a ROM that denies monitoring, only deliver original events: no predicted wheel tail.
        if (!canObserve) return Ticket(owner.forDevice(device), null, smooth = false)
        val fence = devices[device] ?: run {
            // Accept the original physical input during the initial snapshot. A removed ID is
            // never re-created from a queued event; only the system's add callback can revive it.
            val changed = changesBeforeSeed ?: return null
            if (device in changed) return null
            Epoch().also { devices[device] = it }
        }
        return Ticket(owner.forDevice(device), fence)
    }
}
