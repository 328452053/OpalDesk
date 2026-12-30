package io.github.lengsukq.opaldesk.compositor

import android.content.Context
import android.os.UserHandle
import android.os.UserManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val UIDS_PER_USER = 100_000

/** Fail closed on inaccessible profiles: an identical package in the personal profile is not a fallback. */
internal fun desktopProfileAvailable(ctx: Context, id: Int): Boolean {
    if (id == 0) return true
    if (id !in 1..(Int.MAX_VALUE / UIDS_PER_USER)) return false
    val handle = UserHandle.getUserHandleForUid(id * UIDS_PER_USER)
    val users = ctx.getSystemService(UserManager::class.java) ?: return false
    return runCatching { users.isUserUnlocked(handle) && !users.isQuietModeEnabled(handle) }.getOrDefault(false)
}

/** Invalidate previous grants immediately and query Android off the composition/UI thread. */
@Composable
internal fun visibleDesktopProfiles(ctx: Context, candidates: Set<Int>): Set<Int> =
    checkedDesktopProfiles(ctx, candidates).orEmpty()

/** null is still resolving, not locked. Never render an identity before Android grants access. */
@Composable
internal fun checkedDesktopProfiles(ctx: Context, candidates: Set<Int>): Set<Int>? {
    if (candidates.isEmpty()) return emptySet()
    val revision by AppCatalogRepository.revision.collectAsState()
    val allowed = remember(ctx, candidates, revision) { mutableStateOf<Set<Int>?>(null) }
    LaunchedEffect(allowed) {
        allowed.value = withContext(Dispatchers.IO) { candidates.filterTo(mutableSetOf()) { desktopProfileAvailable(ctx, it) } }
    }
    return allowed.value
}
