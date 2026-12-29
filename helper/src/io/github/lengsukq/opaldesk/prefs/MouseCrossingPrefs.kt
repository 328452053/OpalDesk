package io.github.lengsukq.opaldesk.prefs

import android.content.Context
import android.content.SharedPreferences
import io.github.lengsukq.opaldesk.external.SavedDisplayPair
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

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
