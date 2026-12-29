package io.github.lengsukq.opaldesk.notifications

/** Pair a stale-binding reset with rebind, without changing the user's permission. */
internal object NotificationBindingRequest {
    fun submit(
        resetBinding: Boolean,
        supportsReset: Boolean,
        hasGrant: () -> Boolean,
        reset: () -> Unit,
        resetFailed: (Throwable) -> Unit,
        rebind: () -> Unit,
    ) {
        if (!hasGrant()) return
        if (resetBinding && supportsReset) {
            // A failing reset is not grounds to skip the normal request.
            try { reset() } catch (failure: RuntimeException) { resetFailed(failure) }
        }
        if (hasGrant()) rebind()
    }
}
