package io.github.lengsukq.opaldesk.prefs

enum class TaskbarAlignment { LEFT, CENTER, RIGHT }
enum class TaskbarWidgetSide { AUTO, LEFT, RIGHT }

data class TaskbarLayout(
    val apps: TaskbarAlignment = TaskbarAlignment.CENTER,
    val widgets: TaskbarWidgetSide = TaskbarWidgetSide.AUTO,
) {
    /** A widget already on an edge keeps its placement. A middle stack yields to the app strip. */
    fun widgetsOnLeft(region: Int): Boolean = when (widgets) {
        TaskbarWidgetSide.LEFT -> true
        TaskbarWidgetSide.RIGHT -> false
        TaskbarWidgetSide.AUTO -> region == 0 || region == 1 && apps != TaskbarAlignment.LEFT
    }

    companion object {
        internal fun fromSaved(apps: Any?, widgets: Any?) = TaskbarLayout(
            TaskbarAlignment.entries.find { it.name == apps } ?: TaskbarAlignment.CENTER,
            TaskbarWidgetSide.entries.find { it.name == widgets } ?: TaskbarWidgetSide.AUTO,
        )
    }
}
