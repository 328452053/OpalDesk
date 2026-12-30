package io.github.lengsukq.opaldesk.compositor

import android.view.MotionEvent

/** A preview refuses new contacts. An existing contact can reach only the cancellation
 * path on its next event; this prevents clicks in transient, visually fitted geometry. */
internal fun previewAllowsTouch(action: Int, preview: Boolean) =
    !preview || action != MotionEvent.ACTION_DOWN

internal inline fun <T> withPreviewTerminal(event: MotionEvent, preview: Boolean, deliver: (MotionEvent) -> T): T {
    if (!preview || event.actionMasked == MotionEvent.ACTION_CANCEL) return deliver(event)
    val cancel = MotionEvent.obtain(event)
    return try {
        cancel.action = MotionEvent.ACTION_CANCEL
        deliver(cancel)
    } finally { cancel.recycle() }
}

/** A contact must start and finish on the same live display, never on a restored replacement. */
internal class WindowContactSequence {
    data class Target(val displayId: Int, val uniqueId: String, val taskId: Int)
    data class Contact(val downTime: Long, val deviceId: Int, val source: Int)

    private var target: Target? = null
    private var contact: Contact? = null
    private var interruptedByPreview = false

    fun begin(origin: Contact, liveTarget: Target?) {
        contact = origin
        target = liveTarget
        interruptedByPreview = false
    }

    fun accepts(origin: Contact, liveTarget: Target?): Boolean {
        // A delayed terminal from another contact must not discard the current
        // sequence; it still needs to reach the same app as its accepted DOWN.
        if (origin != contact) return false
        if (target == null || target != liveTarget) {
            finish()
            return false
        }
        return true
    }

    /** Even if a divider opens and closes without another app event, its old contact must cancel. */
    fun setPreview(active: Boolean) { if (active && contact != null) interruptedByPreview = true }

    fun mustCancel(preview: Boolean) = preview || interruptedByPreview

    fun finishIf(ended: Boolean) { if (ended) finish() }

    fun finish() {
        target = null
        contact = null
        interruptedByPreview = false
    }
}
