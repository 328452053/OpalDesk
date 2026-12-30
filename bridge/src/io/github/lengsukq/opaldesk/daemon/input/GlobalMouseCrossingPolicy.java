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
    private static final long MIN_SAMPLE_INTERVAL_MS = 4L;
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
        public final boolean contained;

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
            boolean extInHost = clamped >= 0 && clamped + extSpan <= hostSpan;
            boolean hostInExt = clamped <= 0 && clamped + extSpan >= hostSpan;
            this.contained = extInHost || hostInExt;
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

    /** Coalesce high-rate bursts while keeping initial evaluation immediate and preserving armed state. */
    static final class Samples {
        private static final int BTN_MOUSE = 0x110;
        private static final int BTN_TASK = 0x117;
        private static final int EV_KEY = 1;
        private static final int EV_REL = 2;
        private int buttons = -1; // Unknown until the device has supplied an authoritative snapshot.
        private long buttonStateGeneration;
        private long dx, dy, travelX, travelY;
        private long due = Long.MAX_VALUE;
        private long lastEvalMs = Long.MIN_VALUE;
        private final AtomicReference<SeamConfig> nextLayout = new AtomicReference<>();

        // The Binder thread publishes geometry only. The reader owns motion and button state.
        void requestLayout(SeamConfig layout) { nextLayout.set(layout); }
        boolean layoutPending() { return nextLayout.get() != null; }
        boolean buttonsHeld() { return buttons != 0; }
        boolean buttonsKnown() { return buttons >= 0; }
        long buttonStateGeneration() { return buttonStateGeneration; }

        /** A kernel snapshot restores state without treating loss as release or movement. */
        void synchronizeButtons(int mask, GlobalMouseCrossingPolicy policy) {
            buttons = mask >= 0 && mask <= 0xff ? mask : -1;
            buttonStateGeneration++;
            sampled();
            policy.resetForButtonSync();
        }

        boolean applyLayout(GlobalMouseCrossingPolicy policy) {
            SeamConfig next = nextLayout.getAndSet(null);
            if (next == null) return false;
            sampled(); // Keep held buttons, drop movement from the old geometry.
            lastEvalMs = Long.MIN_VALUE;
            policy.changeLayout(next);
            return true;
        }

        void onSynDropped(GlobalMouseCrossingPolicy policy) {
            synchronizeButtons(-1, policy);
        }

        void observe(int type, int code, int value, long now, GlobalMouseCrossingPolicy policy) {
            if (!buttonsKnown()) return;
            if (type == EV_KEY) {
                if (code >= BTN_MOUSE && code <= BTN_TASK) {
                    int bit = 1 << (code - BTN_MOUSE);
                    buttons = value == 0 ? buttons & ~bit : buttons | bit;
                    buttonStateGeneration++;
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
                long earliest = (lastEvalMs == Long.MIN_VALUE || now < lastEvalMs)
                        ? now : Math.max(now, lastEvalMs + MIN_SAMPLE_INTERVAL_MS);
                due = Math.min(due, earliest);
            }
        }

        int timeout(long now, GlobalMouseCrossingPolicy policy) {
            long deadline = policy.hasPendingDwell() ? Math.min(due, policy.edgeSinceMs + DWELL_MS) : due;
            return deadline == Long.MAX_VALUE ? -1 : (int) Math.max(0, deadline - now);
        }

        // Tolerate a 1-count sensor bounce while rejecting real reversals and parallel slides.
        private long outward(int face) {
            long normal = isVertical(face) ? dx : dy;
            long outward = face == SIDE_LEFT || face == SIDE_ABOVE ? -normal : normal;
            long travel = isVertical(face) ? travelX : travelY;
            long parallel = isVertical(face) ? travelY : travelX;
            long inward = (travel - outward) / 2L;
            return outward > 0L && outward >= parallel && inward <= 1L ? outward : 0L;
        }

        boolean isReversalOrSlide(int face) { return (travelX > 0L || travelY > 0L) && outward(face) == 0L; }

        Decision evaluate(GlobalMouseCrossingPolicy policy, int display, float x, float y, long now) {
            lastEvalMs = now;
            Decision decision = policy.evaluate(display, x, y, buttons != 0, now, this);
            sampled();
            return decision;
        }

        void sampled() { due = Long.MAX_VALUE; dx = dy = travelX = travelY = 0; }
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
        resetAll();
        this.blockedUntilMs = 0L;
    }

    private synchronized void changeLayout(SeamConfig layout) {
        config = layout;
        resetAll(); // A pending cooldown still belongs to this device and display.
    }

    public synchronized void onDisplaySwitched(int newDisplayId, long nowMs) {
        this.currentDisplayId = newDisplayId;
        resetAll();
        this.blockedUntilMs = nowMs + COOLDOWN_MS;
    }

    public synchronized void cancel() { resetEdgeProgress(); }

    private synchronized void resetForButtonSync() { resetAll(); }

    private static boolean validPoint(SeamConfig cfg, int displayId, float x, float y) {
        if (cfg == null || !Float.isFinite(x) || !Float.isFinite(y)) return false;
        boolean local = displayId == 0;
        if (!local && displayId != cfg.externalDisplayId) return false;
        int w = local ? cfg.hostW : cfg.extW, h = local ? cfg.hostH : cfg.extH;
        return x >= 0f && y >= 0f && x < w && y < h;
    }

    synchronized boolean isWithdrawnAfterPlacement(int displayId, float x, float y) {
        SeamConfig cfg = this.config;
        if (!validPoint(cfg, displayId, x, y)) return false;
        boolean local = displayId == 0;
        int w = local ? cfg.hostW : cfg.extW, h = local ? cfg.hostH : cfg.extH;
        if (edgeDistance(facingSide(cfg.side, local), w, h, x, y) < REARM_PX) return false;
        armed = true;
        resetEdgeProgress();
        return true;
    }

    public synchronized boolean hasPendingDwell() { return edgeSinceMs >= 0L; }

    /**
     * Evaluates one cursor position sample on {@code displayId}.
     * Position-only observations require a dwell. The global reader can also supply
     * physical movement counts for a faster crossing, with the same seam and drag guards.
     */
    public Decision evaluate(int displayId, float x, float y, boolean buttonsHeld, long nowMs) {
        return evaluate(displayId, x, y, buttonsHeld, nowMs, null);
    }

    private synchronized Decision evaluate(int displayId, float x, float y, boolean buttonsHeld,
            long nowMs, Samples motion) {
        SeamConfig cfg = this.config;
        if (!validPoint(cfg, displayId, x, y)) return clearEdge();
        if (currentDisplayId >= 0 && displayId != currentDisplayId) {
            resetAll();
            currentDisplayId = displayId;
        }
        boolean local = displayId == 0;
        int w = local ? cfg.hostW : cfg.extW, h = local ? cfg.hostH : cfg.extH;
        int face = facingSide(cfg.side, local);
        float along = isVertical(face) ? y : x;
        float distance = edgeDistance(face, w, h, x, y);
        if (buttonsHeld) return clearEdge();
        if (nowMs < blockedUntilMs) {
            if (distance >= REARM_PX) armed = true;
            else if (distance <= EDGE_PX) armed = false;
            lastMs = nowMs;
            return clearEdge();
        }
        if (lastMs >= 0L && (nowMs < lastMs || nowMs - lastMs > APPROACH_GAP_MS)) resetEdgeProgress();
        lastMs = nowMs;
        if (distance >= REARM_PX) { armed = true; return clearEdge(); }
        if (distance > EDGE_PX) return clearEdge();
        int seamStart = local ? cfg.hostSeamStart : cfg.extSeamStart;
        int seamEnd = local ? cfg.hostSeamEnd : cfg.extSeamEnd;
        int span = seamEnd - seamStart;
        // Same integer quarter-span rule as CrossingSeam.usable in Helper.
        float safeCorner = Math.min(CORNER_PX, Math.max(0, span) / 4);
        boolean insideSeam = span > 0f && along >= seamStart + safeCorner && along < seamEnd - safeCorner;
        if (!insideSeam && !cfg.contained) return clearEdge();
        if (motion != null && distance <= PUSH_EDGE_PX) {
            long outward = motion.outward(face);
            if (outward > 0L) {
                if (lastPushMs > 0L && nowMs - lastPushMs > PUSH_WINDOW_MS) pushCounts = 0;
                pushCounts += outward;
                lastPushMs = nowMs;
            } else if (motion.isReversalOrSlide(face)
                    || (lastPushMs > 0L && nowMs - lastPushMs > PUSH_WINDOW_MS)) {
                pushCounts = 0;
            }
        }
        if (edgeSinceMs >= 0L && Math.abs(along - tangent) > SLIDE_PX) return clearEdge();
        if (!armed) return null;
        if (insideSeam) {
            if (edgeSinceMs < 0L) { edgeSinceMs = nowMs; tangent = along; }
            else if (nowMs - edgeSinceMs > MAX_DWELL_MS) return clearEdge();
        } else {
            // Corners and overhangs on contained pairs allow deliberate push only, never passive dwell.
            edgeSinceMs = -1L;
        }
        if (pushCounts < PUSH_COUNTS && !(insideSeam && edgeSinceMs >= 0L && nowMs - edgeSinceMs >= DWELL_MS)) {
            return null;
        }
        int targetDisplay = local ? cfg.externalDisplayId : 0;
        float[] mapped = mapTargetPoint(cfg, local, along);
        resetEdgeProgress();
        // Position-only callers commit immediately. The reader invokes onDisplaySwitched
        // after transfer submission/verification, keeping armed state if placement is aborted.
        if (motion == null) onDisplaySwitched(targetDisplay, nowMs);
        return new Decision(displayId, targetDisplay, mapped[0], mapped[1]);
    }

    private Decision clearEdge() { resetEdgeProgress(); return null; }
    private void resetAll() { armed = false; lastMs = -1L; resetEdgeProgress(); }
    private void resetEdgeProgress() { edgeSinceMs = -1L; pushCounts = 0; lastPushMs = 0L; }
    static boolean isVertical(int side) { return side == SIDE_LEFT || side == SIDE_RIGHT; }
    static int facingSide(int side, boolean local) { return local ? side : (side ^ 1); }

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
