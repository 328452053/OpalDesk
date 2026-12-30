package io.github.lengsukq.opaldesk.compositor

import android.os.UserHandle

private const val PER_USER_UID_RANGE = 100_000

internal fun pinnedShortcutUserId(handle: UserHandle?): Int? {
    if (handle == null) return null
    val userId = handle.hashCode()
    // Android serial numbers are not user IDs. Validate the numeric handle rather than
    // falling back to user zero or a serial that may identify a different profile.
    if (userId !in 0..(Int.MAX_VALUE / PER_USER_UID_RANGE)) return null
    return userId.takeIf { UserHandle.getUserHandleForUid(it * PER_USER_UID_RANGE) == handle }
}
