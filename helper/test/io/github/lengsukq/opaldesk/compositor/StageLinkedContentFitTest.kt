package io.github.lengsukq.opaldesk.compositor

import android.view.MotionEvent
import org.junit.Assert.*
import org.junit.Test

class StageLinkedContentFitTest {
    @Test fun aLiveCircleRemainsCircularAsTheDividerShrinksAndWidensEachSide() {
        val original = 800f to 600f
        val targets = listOf(400f to 600f, 1200f to 600f, 800f to 350f, 800f to 850f, original)
        for ((w,h) in targets + targets.reversed()) {
            val (x,y) = stageLinkedContentFit(original.first, original.second, w, h)
            assertEquals(w / original.first * x, h / original.second * y, .00001f)
            assertTrue(x in 0f..1f && y in 0f..1f)
            assertEquals(1f, maxOf(x,y), .001f)
        }
    }

    @Test fun invalidAndUnchangedFramesDoNotCreateStaleCompensation() {
        assertEquals(1f to 1f, stageLinkedContentFit(800f, 600f, 800f, 600f))
        assertEquals(1f to 1f, stageLinkedContentFit(800f, 600f, 0f, 600f))
        assertEquals(1f to 1f, stageLinkedContentFit(800f, 600f, Float.NaN, 600f))
    }

    @Test fun thePreviewRefusesNewDownButLetsAnAcceptedSequenceBeCancelled() {
        assertFalse(previewAllowsTouch(MotionEvent.ACTION_DOWN, true))
        assertTrue(previewAllowsTouch(MotionEvent.ACTION_MOVE, true))
        assertTrue(previewAllowsTouch(MotionEvent.ACTION_UP, true))
        assertTrue(previewAllowsTouch(MotionEvent.ACTION_CANCEL, true))
        assertTrue(previewAllowsTouch(MotionEvent.ACTION_DOWN, false))
    }

    @Test fun aCancelledDividerDragCannotTurnAnEarlierAppDownIntoALateClick() {
        val sequence = WindowContactSequence()
        val target = WindowContactSequence.Target(2, "display", 4)
        val first = WindowContactSequence.Contact(1L, 2, 3)
        sequence.begin(first, target)
        sequence.setPreview(true)
        sequence.setPreview(false)
        assertTrue(sequence.accepts(first, target))
        assertTrue(sequence.mustCancel(false))
        sequence.finishIf(sequence.mustCancel(false))
        assertFalse(sequence.accepts(first, target))
        val next = first.copy(downTime = 5L)
        sequence.begin(next, target)
        assertTrue(sequence.accepts(next, target))
        assertFalse(sequence.mustCancel(false))
    }
}
