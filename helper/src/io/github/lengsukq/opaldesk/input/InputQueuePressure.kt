package io.github.lengsukq.opaldesk.input

import io.github.lengsukq.opaldesk.diagnostics.OpalLogStore

/** One bounded, content-free window per route. No package, key, text, pointer or device data. */
internal class InputQueuePressure(
    private val route: String,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val report: (String) -> Unit = { OpalLogStore.i("InputPressure", it) },
) {
    private var start = -1L
    private var seen = 0L
    private var kept = 0L
    private var dropped = 0L
    private var depth = 0
    private var maxMs = 0L
    private val bins = LongArray(8)

    @Synchronized fun drained(input: Int, output: Int, lost: Int, queued: Int, ageMs: Long) {
        val now = clock()
        if (start < 0) start = now
        seen += input
        kept += output
        dropped += lost
        depth = maxOf(depth, queued)
        maxMs = maxOf(maxMs, ageMs)
        val bucket = limits.indexOfFirst { ageMs <= it }
        bins[if (bucket < 0) bins.lastIndex else bucket]++
        if (now - start < 30_000L) return
        if (depth >= 8 || maxMs >= 32 || dropped > 0) {
            val goal = (bins.sum() * 95 + 99) / 100
            var n = 0L
            val p95 = bins.indices.firstOrNull { n += bins[it]; n >= goal } ?: bins.lastIndex
            val approx = if (p95 == bins.lastIndex) ">128" else limits[p95].toString()
            report("route=$route in=$seen kept=$kept merged=${seen-kept-dropped} dropped=$dropped peakDepth=$depth waitP95MsUpper=$approx waitMaxMs=$maxMs")
        }
        start = now; seen = 0; kept = 0; dropped = 0; depth = 0; maxMs = 0; bins.fill(0)
    }

    companion object {
        private val limits = longArrayOf(0, 4, 8, 16, 32, 64, 128)
        val preview by lazy { InputQueuePressure("preview") }
        val air by lazy { InputQueuePressure("air-window") }
        val cast by lazy { InputQueuePressure("cast-uplink") }
    }
}
