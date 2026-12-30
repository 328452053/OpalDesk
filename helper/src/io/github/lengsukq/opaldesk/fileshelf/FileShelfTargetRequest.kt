package io.github.lengsukq.opaldesk.fileshelf

import io.github.lengsukq.opaldesk.protocol.CompositorWindow

/** Snapshot the selection and candidates. A recycled ID never becomes an alternative recipient. */
internal class FileShelfTargetRequest(
    files: Set<String>, windows: List<CompositorWindow>,
) {
    val files = files.toSet()
    val windows = windows.toList()

    fun matches(target: CompositorWindow, latest: List<CompositorWindow>): Boolean =
        windows.any { FileShelfDropGuard.sameWindow(it, target) } &&
            latest.any { FileShelfDropGuard.sameWindow(it, target) }

    fun stillAvailable(target: CompositorWindow, latest: List<CompositorWindow>): Boolean =
        matches(target, latest) &&
            latest.any { FileShelfDropGuard.sameWindow(it, target) && FileShelfDelivery.isEligible(it) &&
                it.taskVerified && it.displayUniqueId.isNotBlank() }
}
