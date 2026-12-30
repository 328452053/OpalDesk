package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.protocol.*
import org.junit.Assert.*
import org.junit.Test

class DockProfileBoundaryTest {
    private val ordinary = InstalledAppEntry("qa.doc", ".Main", "Personal")
    private val privateApp = ordinary.copy(label = "Sensitive", userId = 10, profileType = AppProfileKey.PROFILE_PRIVATE)
    private fun window(app: InstalledAppEntry, id: Int = 4) =
        CompositorWindow(id, app.pkg, app.activityClass, "secret task", BridgeProtocol.WinState.LIVE,
            BridgeProtocol.Presentation.FLOATING, WindowRect(0, 0, 80, 60), 80, 60, 160,
            15, 99, 1, true, 1L, false, userId = app.userId, profileType = app.profileType,
            taskVerified = true, displayUniqueId = "virtual:office", geometryInstanceSlot = 2)

    @Test fun pinnedAndRunningSlotsExposeNoProtectedLabelBadgeOrIconKeyUntilBothChecksPass() {
        val all = listOf(ordinary, privateApp).associateBy { it.appKey }
        val pins = all.keys.toList()
        val windows = listOf(window(ordinary), window(privateApp, 7))
        fun slots(catalog: Map<String, InstalledAppEntry>, authorized: Set<Int>) =
            DockSlotPolicy.entries(pins, windows, catalog, true, authorized)
        assertEquals(listOf(ordinary.appKey), slots(all, emptySet()).map { it.appKey })
        assertEquals(listOf(ordinary.appKey), slots(mapOf(ordinary.appKey to ordinary), setOf(10)).map { it.appKey })
        assertEquals(listOf(ordinary.appKey), slots(emptyMap(), emptySet()).map { it.appKey })
        assertEquals(listOf("Personal", "Sensitive"), slots(all, setOf(10)).map { it.label })
        assertFalse(DockSlotPolicy.canPresent(privateApp.appKey, 10, ordinary, true))
        assertFalse(DockSlotPolicy.canPresent(privateApp.appKey, 0, ordinary, true))
        assertFalse(DockSlotPolicy.canPresent(privateApp.appKey, -1, privateApp, true))
        val sleeping = window(privateApp, 8).copy(state = BridgeProtocol.WinState.HIBERNATED)
        assertTrue(DockSlotPolicy.entries(emptyList(), listOf(sleeping), all, true, emptySet()).isEmpty())
    }

    @Test fun recheckAtClickAndAtDispatchRejectLockReplacementOrWorkspaceChangeWithoutBlockingNormalDismiss() {
        val original = window(privateApp)
        var scene = listOf(original)
        var catalog: InstalledAppEntry? = privateApp
        var authorized = true
        var workspace = 1
        var opening = true
        val session = DockMenuSession({ workspace == 1 }, { opening })
        val owners = DockInstanceSet.capture(scene, original.appKey)
        fun current() = session.ownsWorkspace() &&
            DockSlotPolicy.canPresent(original.appKey, original.userId, catalog, authorized) &&
            owners.current(original, scene) != null
        var calls = 0
        val send = { if (current()) calls++; Unit }
        fun click() = invokeDockMenuAction({ session.canClick() && current() }, { opening = false }, send)
        authorized = false; click(); assertEquals(0, calls)
        opening = true; authorized = true; catalog = null; click(); assertEquals(0, calls)
        opening = true; catalog = privateApp; scene = listOf(original.copy(taskId = 100)); click(); assertEquals(0, calls)
        opening = true; scene = listOf(original); workspace = 2; click(); assertEquals(0, calls)
        opening = true; workspace = 1; click(); assertEquals(1, calls)
        // The normal menu dismissed, but its exact owner survived: an async close can finish.
        assertFalse(opening); send(); assertEquals(2, calls)
        authorized = false; send(); assertEquals(2, calls)
        authorized = true; scene = listOf(original.copy(displayUniqueId = "replacement")); send(); assertEquals(2, calls)
        scene = listOf(original.copy(focused = false)); workspace = 2; send(); assertEquals(2, calls)
        // A stale callback from a dismissed menu cannot perform a fresh app-level action.
        workspace = 1; click(); assertEquals(2, calls)
    }

    @Test fun unchangedLeaseSurvivesTitleAndFocusChurnButNotAbsentOwnerOrAmbiguity() {
        val original = window(ordinary)
        val refreshed = original.copy(title = "New title", focused = false)
        val owners = DockInstanceSet.capture(listOf(refreshed), original.appKey)
        assertEquals(refreshed, owners.current(original, listOf(refreshed)))
        assertNull(owners.current(original, listOf(refreshed, refreshed.copy(title = "alias"))))
        assertNull(owners.current(original, listOf(refreshed.copy(userId = 10))))
    }
}
