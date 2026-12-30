package io.github.lengsukq.opaldesk.compositor

import android.os.SystemClock
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.delay

/** One native overlay generation. Stale timeout/cleanup callbacks cannot retire a new still. */
internal class ResizeBridgeRevision {
    var epoch = 0L
        private set
    var current = 0L
        private set

    fun replace(): Long = (++epoch).also { current = it }

    fun owns(revision: Long) = revision > 0L && revision == current

    fun clear() { epoch++; current = 0L }
}

/** A pending compositor readback belongs to one mounted texture and one overlay epoch. */
internal class ResizeReadbackOwner(private val mount: Any, private val epoch: Long) {
    fun matches(currentMount: Any?, currentEpoch: Long) = mount === currentMount && epoch == currentEpoch
}

/** Wait for a settled producer, but stop immediately if another handoff took over. */
internal suspend fun awaitResizeBridgeFrames(
    framesAtSettle: Long, frames: AtomicLong, stillOwned: () -> Boolean,
): Boolean {
    val deadline = SystemClock.uptimeMillis() + ResizeBridgePolicy.POST_SETTLE_FRAME_WAIT_MS
    while (stillOwned() && frames.get() - framesAtSettle < 2L && SystemClock.uptimeMillis() < deadline) delay(16L)
    return stillOwned()
}
