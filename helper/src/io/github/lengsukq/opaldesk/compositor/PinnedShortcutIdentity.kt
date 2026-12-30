package io.github.lengsukq.opaldesk.compositor

import android.os.UserHandle
import android.os.Process
import io.github.lengsukq.opaldesk.protocol.AppProfileKey
import android.os.UserManager
import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo

private const val PER_USER_UID_RANGE = 100_000

internal fun pinnedShortcutUserId(handle: UserHandle?): Int? {
    if (handle == null) return null
    val userId = handle.hashCode()
    // Android serial numbers are not user IDs. Validate the numeric handle rather than
    // falling back to user zero or a serial that may identify a different profile.
    if (userId !in 0..(Int.MAX_VALUE / PER_USER_UID_RANGE)) return null
    return userId.takeIf { UserHandle.getUserHandleForUid(it * PER_USER_UID_RANGE) == handle }
}


private fun Context.pinnedLauncher(): LauncherApps? =
    getSystemService(LauncherApps::class.java)?.takeIf { runCatching { it.hasShortcutHostPermission() }.getOrDefault(false) }

internal fun hasOwnedShortcutHostPermission(ctx: Context): Boolean = ctx.pinnedLauncher() != null

private fun Context.accessibleShortcutProfiles(launcher: LauncherApps): List<UserHandle> {
    val manager = getSystemService(UserManager::class.java) ?: return emptyList()
    val profiles = runCatching { launcher.profiles }.getOrDefault(listOf(Process.myUserHandle()))
    return profiles.filter { handle ->
        runCatching { manager.isUserUnlocked(handle) && !manager.isQuietModeEnabled(handle) }.getOrDefault(false)
    }
}

internal fun ownedPinnedShortcuts(ctx: Context): List<ShortcutInfo> {
    val launcher = ctx.pinnedLauncher() ?: return emptyList()
    return ctx.accessibleShortcutProfiles(launcher).flatMap { handle ->
        val query = LauncherApps.ShortcutQuery().setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
        runCatching { launcher.getShortcuts(query, handle).orEmpty().filter {
            it.isPinned && it.isEnabled && it.userHandle == handle && AppProfileKey.isSupportedShortcutId(it.id)
        } }.getOrDefault(emptyList())
    }.take(256)
}

internal fun findOwnedPinnedShortcut(ctx: Context, pkg: String, id: String, userId: Int): ShortcutInfo? {
    if (!AppProfileKey.isSupportedShortcutId(id)) return null
    val launcher = ctx.pinnedLauncher() ?: return null
    val handle = ctx.accessibleShortcutProfiles(launcher).firstOrNull { pinnedShortcutUserId(it) == userId } ?: return null
    val query = LauncherApps.ShortcutQuery().setPackage(pkg).setShortcutIds(listOf(id))
        .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
    return runCatching { launcher.getShortcuts(query, handle).orEmpty().firstOrNull {
        it.isPinned && it.isEnabled && it.userHandle == handle && it.`package` == pkg && it.id == id
    } }.getOrNull()
}
