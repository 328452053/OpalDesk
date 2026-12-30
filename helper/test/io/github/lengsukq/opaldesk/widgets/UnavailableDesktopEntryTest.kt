package io.github.lengsukq.opaldesk.widgets

import io.github.lengsukq.opaldesk.compositor.InstalledAppEntry
import org.junit.Assert.assertEquals
import org.junit.Test

class UnavailableDesktopEntryTest {
    @Test fun loadingSlotBecomesExactPersonalAppAndNeverOpensMatchingOtherProfile() {
        val app = InstalledAppEntry("org.example.notes", ".Root", "Notes")
        val work = app.copy(userId = 10, profileType = "work")
        val keys = listOf(app.appKey, work.appKey, "org.other#sZm9v", "org.other#u20", "not a package", app.appKey)
        val loading = buildDesktopGridShortcuts(false, listOf(work), keys, false, catalogPending = true, visibleSecondary = { false })
        assertEquals(listOf(DesktopGridShortcutItem.Unavailable(app.appKey, true)), loading)
        val ready = buildDesktopGridShortcuts(false, listOf(work, app), keys, false, visibleSecondary = { false })
        assertEquals(listOf(DesktopGridShortcutItem.App(app)), ready)
        assertEquals(ready.first().stableKey, loading.first().stableKey)
        val unlocked = buildDesktopGridShortcuts(false, listOf(work, app), keys, false)
        assertEquals(listOf(DesktopGridShortcutItem.App(app), DesktopGridShortcutItem.App(work)), unlocked)
    }
}
