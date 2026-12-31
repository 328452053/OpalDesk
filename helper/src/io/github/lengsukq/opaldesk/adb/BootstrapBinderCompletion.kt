package io.github.lengsukq.opaldesk.adb

/** Resolve exactly one outcome after the verified-Binder wait, never retry Root here. */
internal fun completeBootstrapBinderVerification(
    verified: Boolean,
    attemptId: String?,
    logTail: String,
    onVerified: () -> Unit,
    onIdentityFailure: ((String) -> Unit)?,
    onTimeout: (String) -> Unit,
) {
    when {
        verified -> onVerified()
        attemptId != null && onIdentityFailure != null &&
            DaemonBootstrapScripts.hasCurrentAttemptIdentityFailure(logTail, attemptId) ->
            onIdentityFailure(DaemonBootstrapScripts.currentAttemptIdentitySummary(logTail, attemptId))
        else -> onTimeout(logTail)
    }
}
