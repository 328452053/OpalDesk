package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.protocol.WindowRect

/** Workbench-only animation/readback policy. Animation never owns the window transaction. */
internal object StageSwitchMotionPolicy {
    const val MOTION_LONG_EDGE_PX = 1280
    private const val FADE_START_UPSCALE = 1.65f
    private const val FADE_END_UPSCALE = 2.25f

    /** ContentScale.Fit uses the smaller physical-pixel ratio, not the window's long edge. */
    fun snapshotOpacity(bitmapWidth: Int, bitmapHeight: Int, visualWidth: Float, visualHeight: Float): Float {
        if (bitmapWidth <= 0 || bitmapHeight <= 0) return 0f
        val upscale = minOf(visualWidth / bitmapWidth, visualHeight / bitmapHeight)
        val fade = ((upscale - FADE_START_UPSCALE) / (FADE_END_UPSCALE - FADE_START_UPSCALE)).coerceIn(0f, 1f)
        return 1f - fade * fade * (3f - 2f * fade)
    }

    fun shouldFadeToLive(isSettled: Boolean, snapshotOpacity: Float): Boolean =
        isSettled || snapshotOpacity <= .5f

    /** The outer ghost changes both edges on retarget. Fit the image inside its *current*
     * displayed rectangle, not the target layout, to avoid stretching the cached content. */
    fun imageFit(bitmapWidth: Int, bitmapHeight: Int, visualWidth: Float, visualHeight: Float): Pair<Float, Float> {
        if (bitmapWidth <= 0 || bitmapHeight <= 0 || !visualWidth.isFinite() ||
            !visualHeight.isFinite() || visualWidth <= 0f || visualHeight <= 0f) return 0f to 0f
        val scale = minOf(visualWidth / bitmapWidth, visualHeight / bitmapHeight)
        return (bitmapWidth * scale / visualWidth).coerceIn(0f, 1f) to
            (bitmapHeight * scale / visualHeight).coerceIn(0f, 1f)
    }

    fun enabled(speed: Int, systemScale: Float): Boolean = speed > 0 && systemScale.isFinite() && systemScale > 0f

    // A slow optional GPU copy must not impose a visible pause before group switching.
    fun captureBudgetMs(enabled: Boolean, memoryPressure: Int): Long =
        if (enabled && memoryPressure < 2) 16L else 0L

    /** The cache contains the live texture only, never the title bar. */
    fun contentRect(frame: WindowRect, headerPx: Int): WindowRect =
        frame.copy(top = (frame.top + headerPx.coerceAtLeast(0)).coerceAtMost(frame.bottom))

    fun atTarget(window: CompositorWindow, target: WindowRect): Boolean =
        StageLaunchPolicy.fitted(window, target) && !window.isMinimized && !window.isHibernated

}
