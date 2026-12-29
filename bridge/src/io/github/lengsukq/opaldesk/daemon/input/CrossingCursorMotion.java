package io.github.lengsukq.opaldesk.daemon.input;

import java.util.function.Predicate;
import java.util.function.Supplier;

/** Closed-loop positioning for one crossing session. All feedback is in logical display pixels. */
final class CrossingCursorMotion {
    // Small relative reports keep Android pointer acceleration close to its linear range.
    private static final int MAX_STEPS = 6;
    private static final int MAX_REPORTS = 160;
    private static final int MAX_DELTA = 24;
    private static final float TOLERANCE = 8f;
    private static final float INSET = 10f;

    // Carry calibration across return trips, but never across devices or sessions.
    private float gain = 1f;

    interface Movement {
        boolean move(int dx, int dy);
    }

    boolean align(int width, int height, float x, float y, Supplier<float[]> cursor, Movement step) {
        if (width < 100 || height < 100 || !inside(width, height, x, y)) return false;
        x = Math.max(INSET, Math.min(width - 1 - INSET, x));
        y = Math.max(INSET, Math.min(height - 1 - INSET, y));
        float[] current = cursor.get();
        if (!valid(width, height, current)) return false;
        for (int i = 0; i < MAX_STEPS; i++) {
            float ex = x - current[0], ey = y - current[1];
            float error = Math.max(Math.abs(ex), Math.abs(ey));
            if (error <= TOLERANCE) return true;
            float scale = (error > 48f ? .92f : 1f) / gain;
            int dx = counts(ex * scale), dy = counts(ey * scale);
            if (dx == 0 && Math.abs(ex) > TOLERANCE) dx = ex > 0f ? 1 : -1;
            if (dy == 0 && Math.abs(ey) > TOLERANCE) dy = ey > 0f ? 1 : -1;
            if (!step.move(dx, dy)) return false;
            float[] next = cursor.get();
            if (!valid(width, height, next)) return false;
            float mx = next[0] - current[0], my = next[1] - current[1];
            // Do not keep pushing a frozen pointer or fight opposing motion.
            if (mx * dx + my * dy <= 0) return false;
            float gx = measuredGain(dx, mx, next[0], width);
            float gy = measuredGain(dy, my, next[1], height);
            if (gx > 0 || gy > 0) {
                float measured = gx > 0 && gy > 0 ? (gx + gy) / 2 : gx + gy;
                gain = Math.max(.25f, Math.min(8f, measured));
            } else if (Math.abs(next[0] - x) > Math.abs(ex) || Math.abs(next[1] - y) > Math.abs(ey)) {
                // Both axes may clip on a fast device. Reduce the next step instead of oscillating.
                gain = Math.min(8f, gain * 2);
            }
            current = next;
        }
        return Math.abs(x - current[0]) <= TOLERANCE && Math.abs(y - current[1]) <= TOLERANCE;
    }

    private static int counts(float distance) {
        int limit = MAX_REPORTS * MAX_DELTA;
        return Math.max(-limit, Math.min(limit, Math.round(distance)));
    }

    /** A clamped axis underestimates the gain. Short moves amplify rounding noise. */
    static float measuredGain(int counts, float travel, float end, int span) {
        if (end <= 1.5f || end >= span - 2.5f || Math.abs(counts) < 4
                || Math.abs(travel) < 2f || travel * counts <= 0) return 0f;
        return travel / counts;
    }

    private static boolean inside(int width, int height, float x, float y) {
        return x >= 0 && x < width && y >= 0 && y < height;
    }

    private static boolean valid(int width, int height, float[] point) {
        return point != null && point.length == 2 && inside(width, height, point[0], point[1]);
    }

    /** Split one correction without dropping small diagonal components. */
    static boolean emit(int dx, int dy, Predicate<byte[]> report) {
        long span = Math.max(Math.abs((long) dx), Math.abs((long) dy));
        if (span == 0 || span > MAX_DELTA * MAX_REPORTS) return false;
        int count = ((int) span + MAX_DELTA - 1) / MAX_DELTA;
        byte[] event = UhidProtocol.buildInput2Event(new byte[3]);
        int px = 0, py = 0;
        for (int i = 1; i <= count; i++) {
            int x = Math.round((float) dx * i / count), y = Math.round((float) dy * i / count);
            // The left button is always up. The HID descriptor has no other axes.
            event[UhidProtocol.OFFSET_INPUT2_DATA + 1] = (byte) (x - px);
            event[UhidProtocol.OFFSET_INPUT2_DATA + 2] = (byte) (y - py);
            if (!report.test(event)) return false;
            px = x;
            py = y;
        }
        return true;
    }
}
