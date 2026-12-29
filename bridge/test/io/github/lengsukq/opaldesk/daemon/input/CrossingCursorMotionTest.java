package io.github.lengsukq.opaldesk.daemon.input;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static io.github.lengsukq.opaldesk.daemon.input.CrossingCursorMotion.*;
import static org.junit.Assert.*;

public class CrossingCursorMotionTest {
    @Test public void onlyRelativeDeltasAreSentAndASmallDiagonalIsPreserved() {
        for (int[] delta : new int[][]{{4064, -3}, {-3000, 1900}, {-11, -1}, {0, 300}}) {
            int[] totals = new int[3];
            assertTrue(emit(delta[0], delta[1], packet -> {
                ByteBuffer event = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN);
                assertEquals(UhidProtocol.UHID_INPUT2, event.getInt());
                assertEquals(3, event.getShort()); // Only button byte + X + Y. No wheel.
                assertEquals(0, event.get());
                int dx = event.get(), dy = event.get();
                assertTrue(Math.abs(dx) <= 127 && Math.abs(dy) <= 127);
                totals[0] += dx;
                totals[1] += dy;
                totals[2]++;
                return true;
            }));
            assertEquals(delta[0], totals[0]);
            assertEquals(delta[1], totals[1]);
            assertTrue(totals[2] <= 32);
        }
    }

    @Test public void aRevokedSessionOrFailedWriteEndsTheBurstImmediately() {
        int[] writes = {0};
        assertFalse(emit(4065, 0, event -> ++writes[0] < 3));
        assertFalse(emit(0, Integer.MIN_VALUE, event -> ++writes[0] < 3));
        assertEquals(0, writes[0]);
        assertFalse(emit(4000, 800, event -> ++writes[0] < 3));
        assertEquals(3, writes[0]);
    }

    @Test public void invalidOrAlreadyAlignedPositionNeverMoves() {
        Movement unexpected = (dx, dy) -> { throw new AssertionError("unexpected motion"); };
        for (float[] value : new float[][]{null, {}, {0, Float.NaN}, {-1, -1}, {3, 1440}, {2560, 7}}) {
            assertFalse(align(2560, 1440, 1, 500, () -> value, unexpected));
        }
        assertFalse(align(2560, 1440, 2560, 500, () -> new float[]{20, 500}, unexpected));
        assertTrue(align(2560, 1440, 1, 500, () -> new float[]{10, 501}, unexpected));
    }

    @Test public void correctsForPointerSpeedInAllFourDirections() {
        for (float speed : new float[]{.5f, 1f, 2f, 4f, 8f}) {
            for (int[] edge : new int[][]{{1, 440}, {2558, 550}, {800, 1}, {1200, 1438}}) {
                float[] pos = {1280, 720};
                int[] steps = {0};
                assertTrue(align(2560, 1440, edge[0], edge[1], pos::clone, (dx, dy) -> {
                    pos[0] = Math.max(0f, Math.min(2559f, pos[0] + speed * dx));
                    pos[1] = Math.max(0f, Math.min(1439f, pos[1] + speed * dy));
                    return ++steps[0] <= 4;
                }));
                assertEquals(edge[0], pos[0], 18f);
                assertEquals(edge[1], pos[1], 18f);
            }
        }
    }

    @Test public void missingFrozenOrOpposingFeedbackNeverTriggersABlindRetry() {
        for (float[] next : new float[][]{null, {100, 200}, {105, 200}}) {
            int[] writes = {0};
            assertFalse(align(2560, 1440, 1, 200, () -> writes[0] == 0 ? new float[]{100, 200} : next,
                    (dx, dy) -> ++writes[0] > 0));
            assertEquals(1, writes[0]);
        }
    }

    @Test public void nonConvergingPositiveFeedbackIsBounded() {
        int[] writes = {0};
        assertFalse(align(2560, 1440, 1, 200, () -> new float[]{2000 - writes[0], 200},
                (dx, dy) -> ++writes[0] > 0));
        assertEquals(4, writes[0]);
    }
}
