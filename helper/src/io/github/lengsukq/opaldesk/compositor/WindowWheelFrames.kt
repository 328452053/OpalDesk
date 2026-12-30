package io.github.lengsukq.opaldesk.compositor

/** Main-thread owner. The exact Session instance is the generation of each posted frame. */
internal class WindowWheelFrames<T : Any>(
    private val nanos: () -> Long,
    private val schedule: ((Long) -> Unit) -> (() -> Unit),
    private val same: (T, T) -> Boolean,
    private val live: (T) -> Boolean,
    private val send: (T, Float, Float, Float, Float, () -> Boolean) -> Unit,
) {
    private class Session<T>(val target: T, var x: Float, var y: Float, var previous: Long) {
        val acc = SmoothScrollAccumulator()
        @Volatile var revoked = false
        var cancelCallback: (() -> Unit)? = null
    }

    private val sessions = mutableMapOf<Int, Session<T>>()
    internal val activeCount get() = sessions.size

    fun precise(id: Int, target: T, x: Float, y: Float, h: Float, v: Float) {
        if (!live(target) || !x.isFinite() || !y.isFinite() || !h.isFinite() || !v.isFinite()) return
        cancel(id)
        val damp = SmoothScrollAccumulator.APP_SCROLL_DAMP
        val issued = nanos()
        send(target, x, y, h * damp, v * damp) { nanos() - issued <= LONG_FRAME_NS && live(target) }
    }

    fun enqueue(id: Int, target: T, x: Float, y: Float, h: Float, v: Float) {
        if (!x.isFinite() || !y.isFinite() || !h.isFinite() || !v.isFinite() || h == 0f && v == 0f) return
        if (!live(target)) return
        val now = nanos()
        val previous = sessions[id]
        val reusable = previous != null && same(previous.target, target) &&
            now - previous.previous <= LONG_FRAME_NS
        val session = if (reusable) checkNotNull(previous) else {
            cancel(id)
            Session(target, x, y, now)
        }
        session.x = x
        session.y = y
        if (session.acc.isMicroStep(h, v)) {
            emit(session, session.acc.scaleAxis(h), session.acc.scaleAxis(v))
            return
        }
        session.acc.enqueueRaw(h, v)
        if (reusable) return
        sessions[id] = session
        step(id, session, 16.67f)
    }

    fun cancelIf(id: Int, predicate: (T) -> Boolean) {
        if (sessions[id]?.let { predicate(it.target) } == true) cancel(id)
    }

    fun cancelTargets(predicate: (T) -> Boolean) {
        for (id in sessions.keys.toList()) cancelIf(id, predicate)
    }

    fun cancel(id: Int) {
        val old = sessions.remove(id) ?: return
        old.revoked = true
        old.cancelCallback?.invoke()
        old.cancelCallback = null
    }

    private fun step(id: Int, session: Session<T>, dt: Float) {
        val (h, v) = session.acc.stepFrame(dt)
        emit(session, h, v)
        if (sessions[id] !== session) return
        if (!session.acc.hasPending) {
            sessions.remove(id)
            return
        }
        session.cancelCallback = schedule { at ->
            if (sessions[id] !== session) return@schedule
            session.cancelCallback = null
            // Choreographer's vsync time may predate the input callback in the same frame.
            val elapsed = (at - session.previous).coerceAtLeast(0L)
            if (elapsed > LONG_FRAME_NS || !live(session.target)) {
                cancel(id)
            } else {
                session.previous = maxOf(at, session.previous)
                step(id, session, elapsed / 1_000_000f)
            }
        }
    }

    private fun emit(session: Session<T>, h: Float, v: Float) {
        if (h != 0f || v != 0f) {
            val issued = nanos()
            send(session.target, session.x, session.y, h, v) {
                !session.revoked && nanos() - issued <= LONG_FRAME_NS && live(session.target)
            }
        }
    }

    private companion object { const val LONG_FRAME_NS = 100_000_000L }
}
