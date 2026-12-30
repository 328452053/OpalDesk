package io.github.lengsukq.opaldesk.compositor

/** TextureView delivers lifecycle callbacks on its UI thread; identity belongs to its producer, not the view. */
internal class LiveTextureSlot<T : Any> {
    @Volatile private var current: T? = null

    fun attach(producer: T) { current = producer }
    fun owns(producer: T): Boolean = current === producer

    fun clearIfCurrent(producer: T): Boolean {
        if (!owns(producer)) return false
        clear()
        return true
    }

    fun clear(): T? = current.also { current = null }
}
