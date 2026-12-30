package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.protocol.AppProfileKey
import io.github.lengsukq.opaldesk.protocol.CompositorWindow

/** The very same projection feeds rendered icons, titles, accessibility, hover and hit-testing. */
internal object DockSlotPolicy {
    fun canPresent(key: String, id: Int, catalog: InstalledAppEntry?, allowed: Boolean): Boolean {
        if (id < 0 || AppProfileKey.parse(key).second != id) return false
        return id == 0 || (allowed && catalog?.userId == id && catalog.appKey == key)
    }

    fun entries(pins: List<String>, windows: List<CompositorWindow>, catalog: Map<String, InstalledAppEntry>,
        includeRunning: Boolean, visibleProfiles: Set<Int>): List<TaskbarAppSlot> {
        val byKey = windows.groupBy { it.appKey }
        val keys = pins.filterTo(linkedSetOf()) { it in catalog }
        if (includeRunning) keys.addAll(byKey.keys)
        return keys.mapNotNull { key ->
            val info = catalog[key]
            val owned = byKey[key].orEmpty()
            val win = owned.firstOrNull { it.focused && !it.isMinimized } ?: owned.firstOrNull()
            val (pkg, id) = AppProfileKey.parse(key)
            if (win != null && win.userId != id || !canPresent(key, id, info, id in visibleProfiles)) return@mapNotNull null
            // Never substitute a protected task's title, icon, or component for a missing catalog entry.
            if (info != null) TaskbarAppSlot(info.pkg, info.activityClass, info.label, info.userId, info.profileType, info.shortcutId)
            else TaskbarAppSlot(pkg, win?.activityClass.orEmpty(), win?.title ?: pkg, id, "", AppProfileKey.parseShortcutId(key))
        }
    }
}
