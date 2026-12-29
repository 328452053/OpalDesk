package io.github.lengsukq.opaldesk.daemon.input;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-JVM seam geometry, dwell/debounce and re-arm state machine for optional daemon-level
 * global mouse crossing between the built-in display (0) and one wired external display.
 *
 * <p>Kept free of {@code android.*} imports so all rules are deterministically tested on JVM.
 * Side ordinals match {@code MonitorSide} in the helper module:
 * {@code 0 = LEFT, 1 = RIGHT, 2 = ABOVE, 3 = BELOW}.
 */
public final class GlobalMouseCrossingPolicy {
    public static final int SIDE_LEFT = 0;
    public static final int SIDE_RIGHT = 1;
    public static final int SIDE_ABOVE = 2;
    public static final int SIDE_BELOW = 3;

    public static final long DWELL_MS = 160L;
    public static final long MAX_DWELL_MS = 420L;
    public static final long COOLDOWN_MS = 360L;
    public static final long APPROACH_GAP_MS = 300L;
    public static final float EDGE_PX = 2f;
    public static final float CORNER_PX = 24f;
    public static final float SLIDE_PX = 12f;
    public static final float REARM_PX = 26f;

    public static final class SeamConfig {
        public final int externalDisplayId;
        public final int side;
        public final int hostW;
        public final int hostH;
        public final int extW;
        public final int extH;
        public final int offsetPx;
        public final int hostSeamStart;
        public final int hostSeamEnd;
        public final int extSeamStart;
        public final int extSeamEnd;

        public SeamConfig(int externalDisplayId, int side, int hostW, int hostH, int extW, int extH, int offsetPx) {
            this.externalDisplayId = externalDisplayId;
            this.side = side;
            this.hostW = hostW;
            this.hostH = hostH;
            this.extW = extW;
            this.extH = extH;
            boolean vertical = isVertical(side);
            int hostSpan = vertical ? hostH : hostW;
            int extSpan = vertical ? extH : extW;
            int minOverlap = Math.min(48, Math.min(hostSpan, extSpan));
            int clamped = clampInt(offsetPx, -extSpan + minOverlap, hostSpan - minOverlap);
            this.offsetPx = clamped;
            this.hostSeamStart = Math.max(0, clamped);
            this.hostSeamEnd = Math.min(hostSpan, clamped + extSpan);
            this.extSeamStart = clampInt(this.hostSeamStart - clamped, 0, extSpan);
            this.extSeamEnd = clampInt(this.hostSeamEnd - clamped, this.extSeamStart, extSpan);
        }

        public static boolean isValid(int externalDisplayId, int side, int hostW, int hostH, int extW, int extH) {
            return externalDisplayId > 0
                    && side >= SIDE_LEFT && side <= SIDE_BELOW
                    && hostW >= 100 && hostH >= 100
                    && extW >= 100 && extH >= 100;
        }
    }

    public static final class Decision {
        public final int sourceDisplayId;
        public final int targetDisplayId;
        public final float targetX;
        public final float targetY;

        Decision(int sourceDisplayId, int targetDisplayId, float targetX, float targetY) {
            this.sourceDisplayId = sourceDisplayId;
            this.targetDisplayId = targetDisplayId;
            this.targetX = targetX;
            this.targetY = targetY;
        }
    }

    /**
     * Match the framework descriptor, never just a product name. Unknown dump formats,
     * partial enumerations, compound nodes and ambiguous descriptors disable global mode.
     * Only path, descriptor, enabled flag and device classes in the Event Hub are used.
     */
    static String mouseNode(String dump, String descriptor) {
        if (dump == null || descriptor == null || descriptor.isEmpty()) return null;
        int start = dump.indexOf("Event Hub State:");
        Matcher reader = Pattern.compile("(?m)^Input Reader State(?: \\(Nums of device: [0-9]+\\))?:$").matcher(dump);
        if (start < 0 || !reader.find(start)) return null;
        int end = reader.start();
        String found = null;
        String[] nodes = dump.substring(start, end).split("(?m)^    -?[0-9]+: ");
        for (int i = 1; i < nodes.length; i++) {
            String node = nodes[i];
            String path = null, classes = null;
            boolean matches = false, enabled = false;
            for (String line : node.split("\n")) {
                line = line.trim();
                if (line.equals("Descriptor: " + descriptor)) matches = true;
                if (line.equals("Enabled: true")) enabled = true;
                if (line.startsWith("Path: ")) path = line.substring(6);
                if (line.startsWith("Classes: ")) classes = line.substring(9).replace(" ", "");
            }
            if (!matches) continue;
            if (found != null || !enabled || path == null || !path.matches("/dev/input/event[0-9]+")
                    || !("CURSOR|EXTERNAL".equals(classes) || "EXTERNAL|CURSOR".equals(classes))) return null;
            found = path;
        }
        return found;
    }

    /** Coalesce each movement burst, but always sample the final point and any dwell deadline. */
    static final class Samples {
        private static final int BTN_MOUSE = 0x110;
        private static final int BTN_TASK = 0x117;
        private static final int EV_KEY = 1;
        private static final int EV_REL = 2;
        private int buttons;
        private long due = Long.MAX_VALUE;

        void observe(int type, int code, int value, long now, GlobalMouseCrossingPolicy policy) {
            if (type == EV_KEY && code >= BTN_MOUSE && code <= BTN_TASK) {
                int bit = 1 << (code - BTN_MOUSE);
                buttons = value == 0 ? buttons & ~bit : buttons | bit;
                due = Long.MAX_VALUE;
                policy.cancel();
            } else if (type == EV_REL && (code == 0 || code == 1) && value != 0 && buttons == 0) {
                due = Math.min(due, now + 16L);
            }
        }

        int timeout(long now, GlobalMouseCrossingPolicy policy) {
            long deadline = policy.hasPendingDwell() ? Math.min(due, policy.edgeSinceMs + DWELL_MS) : due;
            return deadline == Long.MAX_VALUE ? -1 : (int) Math.max(0, deadline - now);
        }

        void sampled() { due = Long.MAX_VALUE; }
    }

    /** Bound an orphaned reader to four missed Helper status reports. Times include sleep. */
    static final class Heartbeat {
        private static final int TTL_MS = 6_000;
        private volatile long expires;

        Heartbeat(long now) { expires = now + TTL_MS; }

        boolean renew(long now) {
            if (now >= expires) return false;
            expires = now + TTL_MS;
            return true;
        }

        int remaining(long now) { return (int) Math.max(0L, expires - now); }
    }

    private SeamConfig config;
    private boolean armed = false;
    private long lastMs = -1L;
    private long edgeSinceMs = -1L;
    private float tangent = 0f;
    private long blockedUntilMs = 0L;
    private int currentDisplayId = -1;

    public synchronized void configure(SeamConfig config, int currentDisplayId) {
        this.config = config;
        this.currentDisplayId = currentDisplayId;
        resetGesture();
        this.blockedUntilMs = 0L;
    }

    public synchronized void onDisplaySwitched(int newDisplayId, long nowMs) {
        this.currentDisplayId = newDisplayId;
        resetGesture();
        this.blockedUntilMs = nowMs + COOLDOWN_MS;
    }

    public synchronized void cancel() {
        resetGesture();
    }

    public synchronized boolean hasPendingDwell() {
        return edgeSinceMs >= 0L;
    }

    /**
     * Evaluates one cursor position sample on {@code displayId}.
     * Returns a non-null {@link Decision} only when the pointer approached from the interior,
     * stayed on the shared seam for {@link #DWELL_MS}..{@link #MAX_DWELL_MS}, and no mouse
     * button is held (never interrupts drags).
     */
    public synchronized Decision evaluate(
            int displayId,
            float x,
            float y,
            boolean buttonsHeld,
            long nowMs) {
        SeamConfig cfg = this.config;
        if (cfg == null || buttonsHeld || !Float.isFinite(x) || !Float.isFinite(y) || nowMs < blockedUntilMs) {
            resetGesture();
            return null;
        }
        boolean local = (displayId == 0);
        if (!local && displayId != cfg.externalDisplayId) {
            resetGesture();
            return null;
        }
        if (currentDisplayId >= 0 && displayId != currentDisplayId) {
            resetGesture();
            currentDisplayId = displayId;
        }
        int w = local ? cfg.hostW : cfg.extW;
        int h = local ? cfg.hostH : cfg.extH;
        if (x < 0f || y < 0f || x >= w || y >= h) {
            resetGesture();
            return null;
        }
        if (nowMs < lastMs || nowMs - lastMs > APPROACH_GAP_MS) {
            resetGesture();
        }
        lastMs = nowMs;

        int face = facingSide(cfg.side, local);
        boolean vertical = isVertical(face);
        float along = vertical ? y : x;
        float distance = edgeDistance(face, w, h, x, y);
        if (distance >= REARM_PX) {
            armed = true;
            edgeSinceMs = -1L;
            return null;
        }
        int seamStart = local ? cfg.hostSeamStart : cfg.extSeamStart;
        int seamEnd = local ? cfg.hostSeamEnd : cfg.extSeamEnd;
        int span = seamEnd - seamStart;
        // Same integer quarter-span rule as CrossingSeam.usable in Helper.
        float safeCorner = Math.min(CORNER_PX, Math.max(0, span) / 4);
        boolean insideSeam = span > 0f && along >= seamStart + safeCorner && along < seamEnd - safeCorner;
        if (!insideSeam || (distance > EDGE_PX && edgeSinceMs >= 0L)) {
            resetGesture();
            return null;
        }
        if (edgeSinceMs >= 0L && Math.abs(along - tangent) > SLIDE_PX) {
            resetGesture();
            return null;
        }
        if (!armed || distance > EDGE_PX) return null;
        if (edgeSinceMs < 0L) {
            edgeSinceMs = nowMs;
            tangent = along;
            return null;
        }
        long dwell = nowMs - edgeSinceMs;
        if (dwell < DWELL_MS) return null;
        if (dwell > MAX_DWELL_MS) {
            resetGesture();
            return null;
        }
        int targetDisplay = local ? cfg.externalDisplayId : 0;
        float[] mapped = mapTargetPoint(cfg, local, along);
        resetGesture();
        blockedUntilMs = nowMs + COOLDOWN_MS;
        currentDisplayId = targetDisplay;
        return new Decision(displayId, targetDisplay, mapped[0], mapped[1]);
    }

    private void resetGesture() {
        armed = false;
        lastMs = -1L;
        edgeSinceMs = -1L;
    }

    static boolean isVertical(int side) {
        return side == SIDE_LEFT || side == SIDE_RIGHT;
    }

    static int facingSide(int side, boolean local) {
        if (local) return side;
        switch (side) {
            case SIDE_LEFT: return SIDE_RIGHT;
            case SIDE_RIGHT: return SIDE_LEFT;
            case SIDE_ABOVE: return SIDE_BELOW;
            default: return SIDE_ABOVE;
        }
    }

    private static float edgeDistance(int face, int w, int h, float x, float y) {
        switch (face) {
            case SIDE_LEFT: return x;
            case SIDE_RIGHT: return w - 1f - x;
            case SIDE_ABOVE: return y;
            default: return h - 1f - y;
        }
    }

    private static float[] mapTargetPoint(SeamConfig cfg, boolean fromLocal, float alongPx) {
        int srcStart = fromLocal ? cfg.hostSeamStart : cfg.extSeamStart;
        int srcEnd = fromLocal ? cfg.hostSeamEnd : cfg.extSeamEnd;
        int dstStart = fromLocal ? cfg.extSeamStart : cfg.hostSeamStart;
        int dstEnd = fromLocal ? cfg.extSeamEnd : cfg.hostSeamEnd;
        int dstW = fromLocal ? cfg.extW : cfg.hostW;
        int dstH = fromLocal ? cfg.extH : cfg.hostH;
        int dstFace = facingSide(cfg.side, !fromLocal);
        float clampedSrc = clampFloat(alongPx, srcStart, Math.max(srcStart, srcEnd - 1));
        float mappedAlong = clampFloat(clampedSrc - srcStart + dstStart, dstStart, Math.max(dstStart, dstEnd - 1));
        switch (dstFace) {
            case SIDE_LEFT: return new float[]{1f, clampFloat(mappedAlong, 0f, Math.max(0, dstH - 1))};
            case SIDE_RIGHT: return new float[]{Math.max(0, dstW - 2), clampFloat(mappedAlong, 0f, Math.max(0, dstH - 1))};
            case SIDE_ABOVE: return new float[]{clampFloat(mappedAlong, 0f, Math.max(0, dstW - 1)), 1f};
            default: return new float[]{clampFloat(mappedAlong, 0f, Math.max(0, dstW - 1)), Math.max(0, dstH - 2)};
        }
    }

    private static int clampInt(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static float clampFloat(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
