package io.github.lengsukq.opaldesk.extensions.airplay

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Stateful 48 kHz -> 44.1 kHz stereo conversion. One rational clock and FIR history per stream. */
internal class AirPlayPcmResampler {
    private val left = IntArray(TAPS)
    private val right = IntArray(TAPS)
    private var cursor = 0
    private var inputFrame = 0L
    private var nextOutput = 0L

    /** Input/output are interleaved stereo S16LE. Output capacity at least [length] is sufficient. */
    fun convert(input: ByteArray, length: Int, output: ByteArray): Int {
        require(length in 0..input.size && length % 4 == 0 && output.size >= length)
        var produced = 0
        for (offset in 0 until length step 4) {
            left[cursor] = signedSample(input, offset)
            right[cursor] = signedSample(input, offset + 2)
            if (nextOutput / TARGET == inputFrame) {
                val weights = phases[(nextOutput % TARGET).toInt()]
                var l = 0L
                var r = 0L
                var index = cursor
                for (weight in weights) {
                    l += left[index].toLong() * weight
                    r += right[index].toLong() * weight
                    index = if (index == 0) TAPS - 1 else index - 1
                }
                writeSample(output, produced, l)
                writeSample(output, produced + 2, r)
                produced += 4
                nextOutput += SOURCE
            }
            inputFrame++
            cursor = if (cursor + 1 == TAPS) 0 else cursor + 1
        }
        return produced
    }

    fun clear() {
        left.fill(0)
        right.fill(0)
    }

    private fun signedSample(input: ByteArray, offset: Int): Int =
        (input[offset].toInt() and 255) or (input[offset + 1].toInt() shl 8)

    private fun writeSample(out: ByteArray, offset: Int, fixed: Long) {
        val value = ((fixed + (SCALE / 2)) shr 15).coerceIn(-32768L, 32767L).toInt()
        out[offset] = value.toByte()
        out[offset + 1] = (value shr 8).toByte()
    }

    private companion object {
        const val SOURCE = 160
        const val TARGET = 147
        const val TAPS = 48
        const val SCALE = 32768
        // Blackman-windowed low pass. Frequencies above the new Nyquist limit must not fold down.
        val phases = Array(TARGET) { phase ->
            val cutoff = 0.94 * TARGET / SOURCE
            val center = TAPS / 2.0 - phase.toDouble() / TARGET
            val floating = DoubleArray(TAPS) { tap ->
                val delta = tap - center
                val sinc = if (delta == 0.0) cutoff else sin(PI * cutoff * delta) / (PI * delta)
                val angle = 2 * PI * tap / (TAPS - 1)
                sinc * (0.42 - 0.5 * cos(angle) + 0.08 * cos(2 * angle))
            }
            val total = floating.sum()
            IntArray(TAPS) { (floating[it] * SCALE / total).roundToInt() }.also {
                it[TAPS / 2] += SCALE - it.sum() // unit DC gain even after coefficient quantization
            }
        }
    }
}
