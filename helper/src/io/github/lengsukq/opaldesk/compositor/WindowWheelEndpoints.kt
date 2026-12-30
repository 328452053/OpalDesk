package io.github.lengsukq.opaldesk.compositor

import android.content.Context
import android.hardware.input.InputManager
import io.github.lengsukq.opaldesk.BridgeClient

/** One framework listener for all composed windows. Registration and initial enumeration are off the UI thread. */
internal object WindowWheelEndpoints {
    val book = WheelEndpointLifetimes<WindowHoverInputState>()
    private var watch: Watch? = null

    fun attach(context: Context, id: Int, owner: WindowHoverInputState) {
        book.attach(id, owner)
        if (watch != null) return
        Watch(context.applicationContext).also { watch = it; it.start() }
    }

    fun dispose(owner: WindowHoverInputState) {
        book.dispose(owner)
        if (book.ownerCount != 0) return
        watch?.stop(); watch = null
        book.stopDevices()
    }

    private class Watch(private val context: Context) : InputManager.InputDeviceListener {
        @Volatile private var closed = false
        private var registered: InputManager? = null

        fun start() { BridgeClient.ioExec.execute {
            val ids = synchronized(this) {
                if (closed) return@execute
                runCatching {
                    val input = context.getSystemService(InputManager::class.java) ?: return@runCatching null
                    input.registerInputDeviceListener(this, BridgeClient.mainHandler)
                    registered = input
                    input.inputDeviceIds
                }.getOrNull()
            }
            BridgeClient.mainHandler.post {
                if (watch === this && !closed) {
                    if (ids == null) book.monitorUnavailable() else book.seed(ids)
                }
            }
        } }
        fun stop() {
            closed = true
            BridgeClient.ioExec.execute {
                synchronized(this) {
                    runCatching { registered?.unregisterInputDeviceListener(this) }
                    registered = null
                }
            }
        }
        override fun onInputDeviceAdded(deviceId: Int) = change(deviceId, true)
        override fun onInputDeviceChanged(deviceId: Int) = change(deviceId, true)
        override fun onInputDeviceRemoved(deviceId: Int) = change(deviceId, false)
        private fun change(id: Int, present: Boolean) {
            if (watch !== this || closed) return
            book.deviceChanged(id, present)
            WindowSmoothScrollDispatcher.cancelDevice(id)
        }
    }
}
