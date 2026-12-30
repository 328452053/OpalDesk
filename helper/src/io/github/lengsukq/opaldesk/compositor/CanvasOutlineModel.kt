package io.github.lengsukq.opaldesk.compositor

/** Compute occlusion in world coordinates only when the scene changes, not per camera frame. */
internal class CanvasOutlineModel private constructor(val tile: CanvasTile, val occluders: List<CanvasTile>) {
    companion object {
        fun create(backToFront: List<String>, tiles: Map<String, CanvasTile>, focusKey: String?): CanvasOutlineModel? {
            val focused = focusKey?.let(tiles::get) ?: return null
            val index = backToFront.indexOf(focusKey)
            if (index < 0) return null
            if (index == backToFront.lastIndex) return CanvasOutlineModel(focused, emptyList())
            val above = ArrayList<CanvasTile>()
            for (i in index + 1 until backToFront.size) {
                val other = tiles[backToFront[i]] ?: continue
                if (focused.overlaps(other)) above.add(other)
            }
            return CanvasOutlineModel(focused, above)
        }
    }
}
