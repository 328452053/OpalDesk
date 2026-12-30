package io.github.lengsukq.opaldesk.external

import io.github.lengsukq.opaldesk.input.InputQueuePressure

/** Bounded pending MOVE/HOVER slots; click/release/cancel edges are never replaced. */
internal class AirMouseWindowQueue(private val execute: (Runnable) -> Unit) {
    private class Slot(val key: Any?, var send: () -> Unit, val since: Long, val depth: Int,
                       var discarded: Boolean = false, var inputs: Int = 1)
    private var meter: InputQueuePressure? = null
    constructor(meter: InputQueuePressure, execute: (Runnable) -> Unit) : this(execute) { this.meter = meter }
    private var pending = 0
    private var rejected = 0
    private var tail: Slot? = null
    private val pendingMoves = mutableSetOf<Slot>()

    @Synchronized
    fun submit(key: Any?, send: () -> Unit) {
        if (key != null && tail?.key == key) {
            tail?.send = send
            tail?.let { it.inputs++ }
            return
        }
        if (key != null && pendingMoves.size >= 4) { rejected++; return }
        val slot = Slot(key, send, if (meter == null) 0L else System.nanoTime(), ++pending)
        tail = if (key != null) slot else null
        if (key != null) pendingMoves.add(slot)
        execute(Runnable {
            val lost: Int
            val task = synchronized(this) {
                if (tail === slot) tail = null
                pendingMoves.remove(slot)
                pending--
                lost = rejected
                rejected = 0
                slot.send.takeUnless { slot.discarded }
            }
            meter?.drained(slot.inputs + lost, if (task == null) 0 else 1,
                lost + if (task == null) 1 else 0, slot.depth, (System.nanoTime() - slot.since) / 1_000_000L)
            task?.invoke()
        })
    }

    @Synchronized
    fun breakBatch() { tail = null }

    @Synchronized
    fun discardPendingMoves() {
        pendingMoves.forEach { it.discarded = true }
        // Keep slots counted until their scheduled runnables drain.
        tail = null
    }
}
