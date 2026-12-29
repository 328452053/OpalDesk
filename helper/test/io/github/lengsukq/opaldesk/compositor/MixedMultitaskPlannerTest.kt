package io.github.lengsukq.opaldesk.compositor

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.*
import org.junit.Test

class MixedMultitaskPlannerTest {
    private fun plan(preset: MultitaskPreset, windows: Int = 5, width: Int = 1920,
        height: Int = 1080, density: Float = 1f, budget: Int = 6, hide: Boolean = false,
    ) = requireNotNull(MultitaskLayoutPolicy.plan(width, height, density, 0f, (1..windows).toList(),
        0, preset, toolbarAutoHide = hide, vdCapacity = budget))

    @Test fun allMixedPanesAreInteractiveWithSeparateNativeGeometryAndMirroredBounds() {
        for ((left, right) in listOf(MultitaskPreset.MIXED4_LEFT to MultitaskPreset.MIXED4_RIGHT,
            MultitaskPreset.MIXED5_LEFT to MultitaskPreset.MIXED5_RIGHT)) {
            val n = left.portraitColumns + 2
            val a = plan(left, windows = n)
            val b = plan(right, windows = n)
            for (layout in listOf(a, b)) {
                assertEquals(n, layout.mainCapacity)
                assertEquals((1..n).toList(), layout.mainIds)
                assertTrue(StageVacancyPolicy.disjoint(layout.slots.values))
                assertEquals(layout.slots, layout.nativeSlotFrames)
                for ((id, r) in layout.slots) {
                    assertTrue(layout.isMain(id))
                    assertTrue(if (id <= left.portraitColumns) r.height > r.width else r.width > r.height)
                    assertEquals(id, layout.launchTarget(Offset((r.left + r.right) / 2f, (r.top + r.bottom) / 2f)))
                    assertEquals(r, multitaskReplayFrame(layout, id))
                }
            }
            val aPortrait = a.slots.getValue(1)
            val bPortrait = b.slots.getValue(1)
            assertEquals(0, aPortrait.left)
            assertEquals(1920, bPortrait.right)
            assertEquals(aPortrait.width, bPortrait.width)
            assertEquals(aPortrait.height, bPortrait.height)
            assertTrue(a.slots.getValue(n).left > aPortrait.left)
            assertTrue(b.slots.getValue(n).right <= b.slots.getValue(left.portraitColumns).left)
            for (id in a.mainIds) {
                assertEquals(a.slots.getValue(id).left, 1920 - b.slots.getValue(id).right)
                assertEquals(a.slots.getValue(id).right, 1920 - b.slots.getValue(id).left)
            }
            assertEquals(MultitaskDrop.Reorder(listOf(n) + a.order.drop(1).dropLast(1) + 1),
                a.placeExisting(1, n))
        }
    }

    @Test fun geometryAndQuotaSelectOnlyUsableMixedPresetWithGracefulFallback() {
        val selected = MultitaskPreset.MIXED5_LEFT
        assertEquals(selected, plan(selected).preset)
        assertEquals(MultitaskPreset.MIXED4_LEFT, plan(selected, budget = 4).preset)
        assertFalse(plan(selected, budget = 3).preset.isMixed)
        assertFalse(plan(selected, width = 720, height = 1080, density = 2f).preset.isMixed)
        assertFalse(plan(selected, width = 1920, height = 480, density = 1f).preset.isMixed)
        val large = plan(selected, width = 2560, height = 1440, density = 1.5f)
        assertEquals(selected, large.preset)
        assertTrue(large.slots.values.all { it.width >= 260 && it.height >= 260 })
    }

    @Test fun extremelyLargeMixedCanvasKeepsVisibleSlotsButCapsNativeFrameProportionally() {
        val layout = plan(MultitaskPreset.MIXED5_LEFT, width = 7680, height = 4320, budget = 6)
        assertEquals(MultitaskPreset.MIXED5_LEFT, layout.preset)
        assertTrue(layout.slots.values.any { it.width > 4096 || it.height > 4096 })
        for ((id, native) in layout.nativeSlotFrames) {
            val cell = layout.slots.getValue(id)
            assertTrue(native.width in 260..4096 && native.height in 260..4096)
            assertTrue(kotlin.math.abs(native.width.toLong() * cell.height - native.height.toLong() * cell.width)
                <= maxOf(cell.width, cell.height))
            assertEquals(native, multitaskReplayFrame(layout, id))
        }
    }

    @Test fun emptyAndExtraPanesRemainReachableWithoutChangingIdentity() {
        val p = MultitaskPreset.MIXED5_LEFT
        for (n in 1..5) {
            val layout = plan(p, windows = n)
            assertEquals(5 - n, layout.emptyMains.size)
            assertEquals((1..n).toList(), layout.mainIds)
            assertTrue(StageVacancyPolicy.disjoint(layout.slots.values + layout.emptyMains))
            val rects = layout.slots.values + layout.emptyMains + layout.toolbar
            assertEquals(1920L * 1080, rects.sumOf { it.width.toLong() * it.height })
            layout.newAppRail?.let {
                assertEquals(MultitaskLayout.NEW_RAIL_TARGET,
                    layout.launchTarget(Offset((it.left + it.right) / 2f, (it.top + it.bottom) / 2f)))
            }
        }
        val extra = plan(p, windows = 6)
        assertEquals((1..5).toList(), extra.mainIds)
        assertFalse(extra.isMain(6))
        assertTrue(extra.order.contains(6))
        assertTrue(StageVacancyPolicy.disjoint(extra.slots.values))
    }

    @Test fun optedInToolbarReservesOnlyAnEdgeWithoutChangingPresetOrWindowOrder() {
        val p = MultitaskPreset.MIXED5_LEFT
        val ordinary = plan(p)
        val auto = plan(p, hide = true)
        assertFalse(ordinary.toolbarAutoHide)
        assertTrue(auto.toolbarAutoHide)
        assertFalse(auto.toolbarHidden)
        assertTrue(auto.toolbar.height < ordinary.toolbar.height)
        assertEquals(ordinary.order, auto.order)
        assertEquals(ordinary.preset, auto.preset)
        assertTrue(auto.slots.values.all { it.top >= auto.toolbar.bottom })
    }
}
