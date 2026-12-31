package io.github.lengsukq.opaldesk.widgets

import io.github.lengsukq.opaldesk.compositor.InstalledAppEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class UnavailableDesktopEntryTest {
    @Test fun missingAppHasNoTileAndRecoversOnlyFromAnExactVisibleCatalogEntry() {
        val app = InstalledAppEntry("org.example.notes", ".Root", "Notes")
        val work = app.copy(userId = 10, profileType = "work")
        val keys = listOf(app.appKey, work.appKey, "org.other#sZm9v", "org.other#u20", "not a package", app.appKey)
        val missing = buildDesktopGridShortcuts(false, listOf(work), keys, false, visibleSecondary = { false })
        assertEquals(emptyList<DesktopGridShortcutItem>(), missing)
        assertEquals(setOf(DesktopGridShortcutItem.appPlacementKey(app.appKey)), hiddenPersonalPlacementKeys(keys, missing))
        val ready = buildDesktopGridShortcuts(false, listOf(work, app), keys, false, visibleSecondary = { false })
        assertEquals(listOf(DesktopGridShortcutItem.App(app)), ready)
        assertEquals(emptySet<String>(), hiddenPersonalPlacementKeys(keys, ready))
        val unlocked = buildDesktopGridShortcuts(false, listOf(work, app), keys, false)
        assertEquals(listOf(DesktopGridShortcutItem.App(app), DesktopGridShortcutItem.App(work)), unlocked)
    }

    @Test fun absentPersonalAppRetainsItsSlotWhileNewVisibleIconsPackAroundIt() {
        val notes = InstalledAppEntry("org.example.notes", ".Main", "Notes")
        val neighbor = InstalledAppEntry("org.example.photos", ".Main", "Photos")
        val newcomer = InstalledAppEntry("org.example.maps", ".Main", "Maps")
        val saved = listOf(notes.appKey, neighbor.appKey, newcomer.appKey)
        val notesKey = DesktopGridShortcutItem.appPlacementKey(notes.appKey)
        val neighborKey = DesktopGridShortcutItem.appPlacementKey(neighbor.appKey)
        for (adaptive in listOf(true, false)) {
            val original = linkedMapOf(notesKey to (0 to 0), neighborKey to (1 to 0))
            val hidden = buildDesktopGridShortcuts(false, listOf(neighbor, newcomer), saved, false)
            val hiddenKeys = hidden.map { it.stableKey }
            val reserved = hiddenPersonalPlacementKeys(saved, hidden).mapNotNull(original::get).toSet()
            val whileMissing = DesktopPlacementMath.shortcutSlots(hiddenKeys, emptyList(), original, 4, 3, adaptive, reserved)
            assertEquals(listOf(DesktopGridShortcutItem.App(neighbor), DesktopGridShortcutItem.App(newcomer)), hidden)
            assertFalse(whileMissing.contains(original.getValue(notesKey)))
            assertEquals(original.getValue(neighborKey), whileMissing.first())
            val remembered = original + hiddenKeys.zip(whileMissing)
            val restored = buildDesktopGridShortcuts(false, listOf(newcomer, neighbor, notes), saved, false)
            val recovered = DesktopPlacementMath.shortcutSlots(restored.map { it.stableKey }, emptyList(), remembered, 4, 3, adaptive)
            assertEquals(listOf(original.getValue(notesKey)) + whileMissing, recovered)
        }
    }

    @Test fun noPhantomCellsForNeverSeenDefaultsOrLockedPrivateApps() {
        val work = InstalledAppEntry("org.example.notes", ".Main", "Private", userId = 10, profileType = "private")
        val first = InstalledAppEntry("org.example.maps", ".Main", "Maps")
        val saved = listOf("com.google.android.youtube", work.appKey, first.appKey)
        val visible = buildDesktopGridShortcuts(false, listOf(work, first), saved, false, visibleSecondary = { false })
        val prefs = mapOf(DesktopGridShortcutItem.appPlacementKey(work.appKey) to (0 to 0))
        val reserved = hiddenPersonalPlacementKeys(saved, visible).mapNotNull(prefs::get).toSet()
        assertEquals(listOf(DesktopGridShortcutItem.App(first)), visible)
        assertEquals(emptySet<Pair<Int, Int>>(), reserved)
        assertEquals(listOf(0 to 0), DesktopPlacementMath.shortcutSlots(visible.map { it.stableKey }, emptyList(), prefs, 4, 3, true, reserved))
    }

    @Test fun explicitDragAndWidgetOccupancyWinOverOldHiddenCoordinateWithoutOverlap() {
        val explicit = "app_org.example.maps"
        val auto = "app_org.example.photos"
        val hidden = "app_org.example.notes"
        val pref = linkedMapOf(explicit to (0 to 0), hidden to (0 to 0))
        val widget = DesktopWidgetInstance("clock", DesktopWidgetType.CLOCK_TIMER, 1, 0, 1, 1)
        val missing = DesktopPlacementMath.shortcutSlots(listOf(explicit, auto), listOf(widget), pref, 4, 4, true, setOf(0 to 0))
        assertEquals(listOf(0 to 0, 2 to 0), missing)
        val after = DesktopPlacementMath.shortcutSlots(listOf(hidden, explicit, auto), listOf(widget), pref + (auto to missing.last()), 4, 4, true)
        assertEquals(0 to 0, after[1])
        assertEquals(2 to 0, after[2])
        assertEquals(3, after.toSet().size)
        assertFalse(after.contains(1 to 0))
    }
}
