package io.github.lengsukq.opaldesk.compositor

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Display
import android.view.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import io.github.lengsukq.opaldesk.ui.OpalSwitchRow
import kotlin.math.abs
import kotlin.math.sign

internal fun tiltSpeed(delta: Float): Float {
    if (!delta.isFinite()) return 0f
    return sign(delta) * ((abs(delta) - .45f) / 3f).coerceIn(0f, 1f)
}

@Composable
internal fun CanvasTiltSetting(state: CanvasSessionState) {
    val view = LocalView.current
    if (view.display?.displayId != Display.DEFAULT_DISPLAY) return
    val manager = view.context.getSystemService(SensorManager::class.java) ?: return
    if (manager.getDefaultSensor(Sensor.TYPE_GRAVITY) == null) return
    val zh = LocalConfiguration.current.locales[0].language == "zh"
    OpalSwitchRow(if (zh) "倾斜平移 · 实验" else "Tilt to pan · experimental",
        if (zh) "触摸暂停，松手重新校准。退出画布关闭" else "Touch to pause, release to calibrate. Resets on exit.",
        state.tiltEnabled, { state.tiltEnabled = it })
}

@Composable
internal fun CanvasTiltEffect(ui: WorkspaceUiState, viewport: CanvasViewport) {
    val view = LocalView.current
    val state = ui.canvas
    DisposableEffect(state) { onDispose { state.tiltEnabled = false } }
    if (!state.tiltEnabled || view.display?.displayId != Display.DEFAULT_DISPLAY) return
    val manager = view.context.getSystemService(SensorManager::class.java) ?: return
    val sensor = manager.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: return
    val rotation = view.display?.rotation
    val focused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    if (!focused || state.touchDown || state.inputHeld || state.cropEditing || state.navigating ||
        state.settingsOpen || ui.hasAnyOpenOverlay()) return
    DisposableEffect(view, viewport, rotation) {
        val listener = object : SensorEventListener {
            var neutral: Offset? = null
            var previous = 0L
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            override fun onSensorChanged(event: SensorEvent) {
                if (state.touchDown || !view.hasWindowFocus()) { neutral = null; return }
                val x = event.values[0]
                val y = event.values[1]
                val gravity = when (rotation) {
                    Surface.ROTATION_90 -> Offset(y, x)
                    Surface.ROTATION_180 -> Offset(-x, y)
                    Surface.ROTATION_270 -> Offset(-y, -x)
                    else -> Offset(x, -y)
                }
                val dt = ((event.timestamp - previous) * 1e-9f).coerceIn(0f, .05f)
                previous = event.timestamp
                val rest = neutral ?: run { neutral = gravity; return }
                val dx = tiltSpeed(gravity.x - rest.x) * viewport.width * dt
                val dy = tiltSpeed(gravity.y - rest.y) * viewport.height * dt
                if (dx != 0f || dy != 0f) state.direct(CanvasGeometry.panBy(state.camera, dx, dy, viewport))
            }
        }
        if (!manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)) state.tiltEnabled = false
        onDispose { manager.unregisterListener(listener) }
    }
}
