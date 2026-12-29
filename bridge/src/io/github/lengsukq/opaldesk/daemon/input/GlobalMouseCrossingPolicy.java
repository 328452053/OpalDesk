package io.github.lengsukq.opaldesk.daemon.input;

import java.util.concurrent.atomic.AtomicReference;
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
    public static final long COOLDOWN_MS = 300L;
    public static final long APPROACH_GAP_MS = 300L;
    public static final float EDGE_PX = 2f;
    public static final float CORNER_PX = 24f;
    public static final float SLIDE_PX = 12f;
    public static final float REARM_PX = 28f;
    private static final float PUSH_EDGE_PX = 1f;
    private static final int PUSH_COUNTS = 8;
    private static final long PUSH_WINDOW_MS = 140L;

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
        private final float sourceAlong;

        Decision(int sourceDisplayId, int targetDisplayId, float targetX, float targetY, float sourceAlong) {
            this.sourceDisplayId = sourceDisplayId;
            this.targetDisplayId = targetDisplayId;
            this.targetX = targetX;
            this.targetY = targetY;
            this.sourceAlong = sourceAlong;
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
        private long dx, dy, travelX, travelY;
        private long due = Long.MAX_VALUE;
        private Decision pending;
        private final AtomicReference<SeamConfig> nextLayout = new AtomicReference<>();

        // The Binder thread publishes geometry only. The reader owns motion and button state.
        void requestLayout(SeamConfig layout) { nextLayout.set(layout); }
        boolean layoutPending() { return nextLayout.get() != null; }

        boolean applyLayout(GlobalMouseCrossingPolicy policy) {
            SeamConfig next = nextLayout.getAndSet(null);
            if (next == null) return false;
            sampled(); // Keep held buttons, drop movement and placement from the old geometry.
            policy.changeLayout(next);
            return true;
        }

        void observe(int type, int code, int value, long now, GlobalMouseCrossingPolicy policy) {
            if (type == EV_KEY) {
                if (code >= BTN_MOUSE && code <= BTN_TASK) {
                    int bit = 1 << (code - BTN_MOUSE);
                    buttons = value == 0 ? buttons & ~bit : buttons | bit;
                }
                sampled(); // Keep the button mask until the physical release is observed.
                policy.cancel();
            } else if (type == EV_REL && (code == 0 || code == 1) && value != 0 && buttons == 0) {
                if (code == 0) {
                    dx += value;
                    travelX += Math.abs((long) value);
                } else {
                    dy += value;
                    travelY += Math.abs((long) value);
                }
                due = Math.min(due, now + 16L);
            }
        }

        int timeout(long now, GlobalMouseCrossingPolicy policy) {
            long deadline = policy.hasPendingDwell() ? Math.min(due, policy.edgeSinceMs + DWELL_MS) : due;
            return deadline == Long.MAX_VALUE ? -1 : (int) Math.max(0, deadline - now);
        }

        // Count only a deliberate outward push. Coalescing must not hide reversals or a slide.
        private long outward(int face) {
            long normal = isVertical(face) ? dx : dy;
            long outward = face == SIDE_LEFT || face == SIDE_ABOVE ? -normal : normal;
            long travel = isVertical(face) ? travelX : travelY;
            long parallel = isVertical(face) ? travelY : travelX;
            return outward == travel && outward >= parallel ? outward : 0L;
        }

        Decision evaluate(GlobalMouseCrossingPolicy policy, int display, float x, float y, long now) {
            Decision decision = policy.evaluate(display, x, y, buttons != 0, now, this);
            sampled();
            return decision;
        }

        void recheckAfterPlacement(Decision decision, long started) {
            pending = decision;
            due = started; // Zero-timeout poll, even when placement ended with no further motion.
        }

        boolean awaitingRecheck() { return pending != null; }

        void sampled() {
            pending = null;
            due = Long.MAX_VALUE;
            dx = dy = travelX = travelY = 0;
        }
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
    private long pushCounts;
    private long lastPushMs;
    private long blockedUntilMs = 0L;
    private int currentDisplayId = -1;

    public synchronized void configure(SeamConfig config, int currentDisplayId) {
        this.config = config;
        this.currentDisplayId = currentDisplayId;
        resetGesture();
        this.blockedUntilMs = 0L;
    }

    private synchronized void changeLayout(SeamConfig layout) {
        config = layout;
        resetGesture(); // A pending cooldown still belongs to this device and display.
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
     * Position-only observations require a dwell. The global reader can also supply
     * physical movement counts for a faster crossing, with the same seam and drag guards.
     */
    public Decision evaluate(
            int displayId,
            float x,
            float y,
            boolean buttonsHeld,
            long nowMs) {
        return evaluate(displayId, x, y, buttonsHeld, nowMs, null);
    }

    private synchronized Decision evaluate(int displayId, float x, float y, boolean buttonsHeld,
            long nowMs, Samples motion) {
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
        int face = facingSide(cfg.side, local);
        if (nowMs < lastMs || nowMs - lastMs > APPROACH_GAP_MS) {
            // A single fast report after an idle pause can cover the whole approach.
            // Keep only a previously armed interior approach with fresh outward motion.
            boolean resume = armed && edgeSinceMs < 0 && nowMs > lastMs
                    && motion != null && motion.outward(face) > 0;
            resetGesture();
            armed = resume;
        }
        lastMs = nowMs;

        boolean vertical = isVertical(face);
        float along = vertical ? y : x;
        float distance = edgeDistance(face, w, h, x, y);
        if (distance >= REARM_PX) {
            armed = true;
            edgeSinceMs = -1L;
            pushCounts = 0;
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
        if (motion != null && motion.pending != null) {
            Decision pending = motion.pending;
            boolean stillPushing = (motion.travelX == 0 && motion.travelY == 0) || motion.outward(face) > 0;
            return displayId == pending.sourceDisplayId && nowMs >= motion.due
                    && nowMs - motion.due <= PUSH_WINDOW_MS && stillPushing
                    && distance <= EDGE_PX && Math.abs(along - pending.sourceAlong) <= SLIDE_PX
                    ? pending : null;
        }
        if (!armed || distance > EDGE_PX) return null;
        long outward = motion != null && distance <= PUSH_EDGE_PX ? motion.outward(face) : 0L;
        if (outward == 0L || nowMs - lastPushMs > PUSH_WINDOW_MS) pushCounts = 0;
        if (outward > 0L) {
            pushCounts += outward;
            lastPushMs = nowMs;
        }
        if (edgeSinceMs < 0L) {
            edgeSinceMs = nowMs;
            tangent = along;
        }
        long dwell = nowMs - edgeSinceMs;
        if (dwell < DWELL_MS && pushCounts < PUSH_COUNTS) return null;
        if (dwell > MAX_DWELL_MS) {
            resetGesture();
            return null;
        }
        int targetDisplay = local ? cfg.externalDisplayId : 0;
        float[] mapped = mapTargetPoint(cfg, local, along);
        resetGesture();
        // Position-only callers commit immediately. The reader invokes onDisplaySwitched
        // after native verification, so a cancelled placement never starts a cooldown.
        if (motion == null) onDisplaySwitched(targetDisplay, nowMs);
        return new Decision(displayId, targetDisplay, mapped[0], mapped[1], along);
    }

    private void resetGesture() {
        armed = false;
        lastMs = -1L;
        edgeSinceMs = -1L;
        pushCounts = 0;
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
