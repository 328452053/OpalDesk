package io.github.lengsukq.opaldesk.compositor

/** A finger may cross the inward slop in many small samples. Track the net displacement. */
internal class DockRevealGesture(private val inwardSign: Float, private val thresholdPx: Float) {
    private var distance = 0f

    fun reset() { distance = 0f }

    fun move(axisDelta: Float): Boolean {
        if (!axisDelta.isFinite()) return false
        distance += axisDelta * inwardSign
        return distance >= thresholdPx
    }
}
