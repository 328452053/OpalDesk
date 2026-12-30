package io.github.lengsukq.opaldesk.prefs

import android.content.Context
import android.content.SharedPreferences
import io.github.lengsukq.opaldesk.external.SavedDisplayPair
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Appearance only; never used to calibrate input coordinates or pointer speed. */
internal object SoftwareCursorScale {
    const val DEFAULT = 1f
    val choices = listOf(.75f, DEFAULT, 1.25f, 1.5f, 2f)

    fun normalize(value: Float): Float {
        if (!value.isFinite()) return DEFAULT
        return choices.minBy { kotlin.math.abs(it - value.coerceIn(choices.first(), choices.last())) }
    }

    /** Keep the original drawable hotspot in place when enlarging its artwork. */
    fun artworkOffset(hotspot: Float, scale: Float): Float = hotspot * (1f - scale)
}

/** Separate physical mouse settings and shared software pointer appearance. */
data class MousePointerConfig(
    val precision: Boolean = false,
    val nativeSpeed: Float = AppPrefs.DEFAULT_TRACKPAD_SENSITIVITY,
    val gain: Float = 1f,
    val acceleration: Boolean = false,
    val softwareCursorScale: Float = SoftwareCursorScale.DEFAULT,
) {
    fun normalized() = copy(
        nativeSpeed = nativeSpeed.takeIf { it.isFinite() }?.coerceIn(.5f, 3f) ?: AppPrefs.DEFAULT_TRACKPAD_SENSITIVITY,
        softwareCursorScale = SoftwareCursorScale.normalize(softwareCursorScale),
        gain = gain.takeIf { it.isFinite() }?.coerceIn(.1f, 5f) ?: 1f,
    )
}

object MousePointerPrefs {
    private const val KEY_PRECISION = "mouse_precision"
    private const val KEY_NATIVE = "mouse_native_speed"
    private const val KEY_GAIN = "mouse_precision_gain"
    private const val KEY_ACCELERATION = "mouse_precision_acceleration"
    private const val KEY_SOFTWARE_CURSOR_SCALE = "mouse_software_cursor_scale"
    private val state = MutableStateFlow(MousePointerConfig())
    val config = state.asStateFlow()

    internal fun hydrate(p: android.content.SharedPreferences) {
        state.value = MousePointerConfig(
            p.getBoolean(KEY_PRECISION, false),
            p.getFloat(KEY_NATIVE, AppPrefs.DEFAULT_TRACKPAD_SENSITIVITY),
            p.getFloat(KEY_GAIN, 1f),
            p.getBoolean(KEY_ACCELERATION, false),
            runCatching { p.getFloat(KEY_SOFTWARE_CURSOR_SCALE, SoftwareCursorScale.DEFAULT) }
                .getOrDefault(SoftwareCursorScale.DEFAULT),
        ).normalized()
    }

    fun update(ctx: Context, transform: (MousePointerConfig) -> MousePointerConfig) {
        AppPrefs.hydrateFlows(ctx)
        val next = transform(state.value).normalized()
        if (next == state.value) return
        state.value = next
        AppPrefs.sharedPrefs(ctx)?.edit()?.putBoolean(KEY_PRECISION, next.precision)
            ?.putFloat(KEY_NATIVE, next.nativeSpeed)?.putFloat(KEY_GAIN, next.gain)
            ?.putBoolean(KEY_ACCELERATION, next.acceleration)
            ?.putFloat(KEY_SOFTWARE_CURSOR_SCALE, next.softwareCursorScale)?.apply()
    }
}

/** Never persist an input device ID, descriptor or the current side of the cursor. */
internal object MouseCrossingPrefs {
    private const val AUTO = "wired_mouse_auto_switch"
    private const val PAIR = "wired_mouse_display_pair"
    private val enabled = MutableStateFlow(false)
    private val saved = MutableStateFlow(SavedDisplayPair.parse(null))
    val automatic = enabled.asStateFlow()
    val pair = saved.asStateFlow()

    fun hydrate(prefs: SharedPreferences) {
        saved.value = SavedDisplayPair.parse(prefs.getString(PAIR, null))
        enabled.value = prefs.getBoolean(AUTO, false)
    }

    fun setAutomatic(context: Context?, value: Boolean) {
        AppPrefs.hydrateFlows(context)
        if (enabled.value == value) return
        AppPrefs.sharedPrefs(context)?.edit()?.putBoolean(AUTO, value)?.apply()
        enabled.value = value
    }

    fun setPair(context: Context, pair: SavedDisplayPair) {
        AppPrefs.sharedPrefs(context)?.edit()?.putString(PAIR, pair.serialize())?.apply()
        saved.value = pair
    }
}
