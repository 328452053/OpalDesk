package io.github.lengsukq.opaldesk.daemon.input;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static io.github.lengsukq.opaldesk.daemon.input.CrossingCursorMotion.*;
import static org.junit.Assert.*;

public class CrossingCursorMotionTest {
    private final CrossingCursorMotion motion = new CrossingCursorMotion();

    @Test public void onlyRelativeDeltasAreSentAndASmallDiagonalIsPreserved() {
        for (int[] delta : new int[][]{{3840, -3}, {-3000, 1900}, {-11, -1}, {0, 300}}) {
            int[] totals = new int[3];
            assertTrue(emit(delta[0], delta[1], packet -> {
                ByteBuffer event = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN);
                assertEquals(UhidProtocol.UHID_INPUT2, event.getInt());
                assertEquals(3, event.getShort()); // Only button byte + X + Y. No wheel.
                assertEquals(0, event.get());
                int dx = event.get(), dy = event.get();
                assertTrue(Math.abs(dx) <= 24 && Math.abs(dy) <= 24);
                totals[0] += dx;
                totals[1] += dy;
                totals[2]++;
                return true;
            }));
            assertEquals(delta[0], totals[0]);
            assertEquals(delta[1], totals[1]);
            assertTrue(totals[2] <= 160);
        }
    }

    @Test public void aRevokedSessionOrFailedWriteEndsTheBurstImmediately() {
        int[] writes = {0};
        assertFalse(emit(3841, 0, event -> ++writes[0] < 3));
        assertFalse(emit(0, Integer.MIN_VALUE, event -> ++writes[0] < 3));
        assertEquals(0, writes[0]);
        assertFalse(emit(3840, 800, event -> ++writes[0] < 3));
        assertEquals(3, writes[0]);
    }

    @Test public void invalidOrAlreadyAlignedPositionNeverMoves() {
        Movement unexpected = (dx, dy) -> { throw new AssertionError("unexpected motion"); };
        for (float[] value : new float[][]{null, {}, {0, Float.NaN}, {-1, -1}, {3, 1440}, {2560, 7}}) {
            assertFalse(motion.align(2560, 1440, 1, 500, () -> value, unexpected));
        }
        assertFalse(motion.align(2560, 1440, 2560, 500, () -> new float[]{20, 500}, unexpected));
        assertTrue(motion.align(2560, 1440, 1, 500, () -> new float[]{10, 501}, unexpected));
    }

    @Test public void correctsForPointerSpeedInAllFourDirections() {
        for (float speed : new float[]{.5f, 1f, 2f, 4f, 8f}) {
            for (int[] edge : new int[][]{{1, 440}, {2558, 550}, {800, 1}, {1200, 1438}}) {
                float[] pos = {1280, 720};
                int[] steps = {0};
                assertTrue(motion.align(2560, 1440, edge[0], edge[1], pos::clone, (dx, dy) -> {
                    pos[0] = Math.max(0f, Math.min(2559f, pos[0] + speed * dx));
                    pos[1] = Math.max(0f, Math.min(1439f, pos[1] + speed * dy));
                    return ++steps[0] <= 6;
                }));
                assertEquals(edge[0], pos[0], 18f);
                assertEquals(edge[1], pos[1], 18f);
            }
        }
    }

    @Test public void missingFrozenOrOpposingFeedbackNeverTriggersABlindRetry() {
        for (float[] next : new float[][]{null, {100, 200}, {105, 200}}) {
            int[] writes = {0};
            assertFalse(motion.align(2560, 1440, 1, 200, () -> writes[0] == 0 ? new float[]{100, 200} : next,
                    (dx, dy) -> ++writes[0] > 0));
            assertEquals(1, writes[0]);
        }
    }

    @Test public void nonConvergingPositiveFeedbackIsBounded() {
        int[] writes = {0};
        assertFalse(motion.align(2560, 1440, 1, 200, () -> new float[]{2000 - writes[0], 200},
                (dx, dy) -> ++writes[0] > 0));
        assertEquals(6, writes[0]);
    }

    @Test public void aTransientReadbackFailureDoesNotDisableLaterBidirectionalPlacement() {
        float[] pos = {1280, 720};
        for (int attempt = 0; attempt < 3; attempt++) {
            assertFalse(motion.align(2560, 1440, 1, 700, pos::clone, (dx, dy) -> true));
        }
        for (int target : new int[]{1, 2558, 1, 2558}) {
            int[] writes = {0};
            assertTrue(motion.align(2560, 1440, target, 700, pos::clone, (dx, dy) -> {
                pos[0] = Math.max(0, Math.min(2559, pos[0] + dx * 1.5f));
                pos[1] = Math.max(0, Math.min(1439, pos[1] + dy * 1.5f));
                return ++writes[0] <= 6;
            }));
            assertEquals(target < 10 ? 10 : 2549, pos[0], 8f);
            assertEquals(700, pos[1], 8f);
        }
    }

    @Test public void stableGainIsReusedAndClippedOrTinySamplesAreDiscarded() {
        assertEquals(0f, measuredGain(-100, -100, 0, 1440), 0f);
        assertEquals(0f, measuredGain(40, 100, 1439, 1440), 0f);
        assertEquals(0f, measuredGain(3, 3, 600, 1440), 0f);
        assertEquals(0f, measuredGain(-20, 10, 600, 1440), 0f);
        assertEquals(.5f, measuredGain(-20, -10, 600, 1440), 0f);
        float[] pos = {1200, 900};
        assertTrue(motion.align(2560, 1440, 10, 900, pos::clone, (dx, dy) -> {
            pos[0] += dx * .5f;
            return true;
        }));
        pos[0] = 1200;
        assertFalse(motion.align(2560, 1440, 10, 900, pos::clone, (dx, dy) -> {
            assertEquals(Math.round((10 - 1200) * .92f / .5f), dx);
            return false;
        }));
    }

    @Test public void minimumGainCanTraverseA4kPanelWithinSixSteps() {
        float[] pos = {3839, 2000};
        int[] steps = {0};
        assertTrue(motion.align(3840, 2160, 1, 700, pos::clone, (dx, dy) -> {
            assertTrue(Math.abs(dx) <= 3840 && Math.abs(dy) <= 3840);
            pos[0] += dx * .25f;
            pos[1] += dy * .25f;
            return ++steps[0] <= 6;
        }));
        assertEquals(10, pos[0], 8f);
        assertEquals(700, pos[1], 8f);
    }

    @Test public void maxGainSmallResidualErrorStillEmitsCorrectiveCount() {
        // Calibrate gain to 8 px/count in the interior so boundary clamping does not discard the sample.
        float[] pos = {1360, 500};
        assertTrue(motion.align(2560, 1440, 1280, 500, pos::clone, (dx, dy) -> {
            pos[0] += dx * 8f;
            return true;
        }));
        pos[0] = 1289f; // Error is 9 px (> 8 px tolerance) at gain 8 px/count.
        int[] sent = {0};
        assertTrue(motion.align(2560, 1440, 1280, 500, pos::clone, (dx, dy) -> {
            sent[0] = dx;
            pos[0] += dx * 8f;
            return true;
        }));
        assertEquals(-1, sent[0]);
        assertEquals(1280f, pos[0], 8f);
    }
}
