package io.github.lengsukq.opaldesk.daemon.input;

import java.util.function.Predicate;
import java.util.function.Supplier;

/** Bounded corrections for a target display whose actual system cursor can be read. */
final class CrossingCursorMotion {
    private static final int MAX_STEPS = 4;
    private static final int MAX_REPORTS = 32;
    private static final int MAX_DELTA = 127;
    private static final float TOLERANCE = 8f;
    private static final float INSET = 10f;

    private CrossingCursorMotion() {}

    interface Movement {
        boolean move(int dx, int dy);
    }

    static boolean align(int width, int height, float x, float y, Supplier<float[]> cursor, Movement step) {
        if (width < 100 || height < 100 || !inside(width, height, x, y)) return false;
        // Stay off the exact edge even after small rounding / pointer acceleration errors.
        x = Math.max(INSET, Math.min(width - 1 - INSET, x));
        y = Math.max(INSET, Math.min(height - 1 - INSET, y));
        // Start with a short probe so accelerated mice don't jump straight to a corner.
        float gain = 4f;
        float[] current = cursor.get();
        if (!valid(width, height, current)) return false;
        for (int i = 0; i < MAX_STEPS; i++) {
            float ex = x - current[0], ey = y - current[1];
            float error = Math.max(Math.abs(ex), Math.abs(ey));
            if (error <= TOLERANCE) return true;
            float scale = Math.min((error > 48f ? .92f : 1f) / gain, MAX_REPORTS * MAX_DELTA / error);
            int dx = Math.round(ex * scale), dy = Math.round(ey * scale);
            if (!step.move(dx, dy)) return false;
            float[] next = cursor.get();
            if (!valid(width, height, next)) return false;
            // Use the actual travel along the requested direction. Don't keep pushing a
            // frozen pointer or try to fight movement in the opposite direction.
            float travel = (next[0] - current[0]) * dx + (next[1] - current[1]) * dy;
            if (travel <= 0) return false;
            gain = Math.max(.25f, Math.min(8f, travel / (dx * dx + dy * dy)));
            current = next;
        }
        return Math.abs(x - current[0]) <= TOLERANCE && Math.abs(y - current[1]) <= TOLERANCE;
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
