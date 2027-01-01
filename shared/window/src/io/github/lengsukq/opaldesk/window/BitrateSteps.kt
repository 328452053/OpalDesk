package io.github.lengsukq.opaldesk.window

/** Automatic is a mode, never a zero-speed step. Preserve values saved by older builds. */
object BitrateSteps {
    val presets = listOf(8_000, 16_000, 24_000, 36_000, 50_000, 80_000, 100_000)
    const val INITIAL_MANUAL = 24_000

    fun choices(current: Int): List<Int> =
        if (current > 0 && current !in presets) (presets + current).sorted() else presets

    fun label(kbps: Int): String =
        java.math.BigDecimal.valueOf(kbps.toLong(), 3).stripTrailingZeros().toPlainString() + " Mbps"
}
