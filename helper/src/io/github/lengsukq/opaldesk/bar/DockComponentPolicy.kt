package io.github.lengsukq.opaldesk.bar


internal data class DockCapabilities(
    val shelf: Boolean,
    val keyboard: Boolean,
    val widgets: Boolean,
    val canCollapse: Boolean,
    val stageMode: Boolean,
)

internal data class DockComponentPlan(
    val regions: List<List<String>>,
    val recovery: List<String>,
) {
    val orderedItems: List<String> get() = regions.flatten() + recovery
}

internal object DockComponentPolicy {
    /** Old layouts may have no power item. Keep user placements, including hidden zones. */
    fun screenButton(layout: BarLayout, enabled: Boolean): BarLayout {
        val id = BarComponentId.SCREEN_OFF
        val placed = layout.zones.values.any { zone -> zone.items.any { it.id == id } }
        val next = if (placed || !enabled) layout else layout.move(id, BarRegion.RIGHT, Int.MAX_VALUE)
        return next.setItemVisible(id, enabled)
    }

    fun resolve(layout: BarLayout, capabilities: DockCapabilities): DockComponentPlan {
        val clean = BarComponentRegistry.sanitize(BarKind.DOCK, layout)
        val regions = BarRegion.entries.map { region ->
            clean.visibleItems(region).filter { isAvailable(it, capabilities) }
        }
        val visible = regions.flatten().toSet()
        val recovery = buildList {
            if (BarComponentId.CONTROL !in visible && BarComponentId.SETTINGS !in visible) add(BarComponentId.SETTINGS)
            if (capabilities.canCollapse && BarComponentId.COLLAPSE !in visible) add(BarComponentId.COLLAPSE)
            if (capabilities.stageMode && BarComponentId.APPS !in visible) add(BarComponentId.APPS)
            if (capabilities.stageMode && BarComponentId.EXPOSE !in visible) add(BarComponentId.EXPOSE)
        }
        return DockComponentPlan(regions, recovery)
    }

    private fun isAvailable(id: String, capabilities: DockCapabilities): Boolean = when (id) {
        BarComponentId.SHELF -> capabilities.shelf
        BarComponentId.KEYBOARD -> capabilities.keyboard
        BarComponentId.WIDGETS -> capabilities.widgets
        BarComponentId.COLLAPSE -> capabilities.canCollapse
        BarComponentId.DESKTOP -> !capabilities.stageMode
        else -> true
    }
}
