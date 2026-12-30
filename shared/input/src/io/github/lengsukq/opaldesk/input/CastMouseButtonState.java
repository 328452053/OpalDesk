package io.github.lengsukq.opaldesk.input;

/** Owns only button edges accepted by the Cast transport queue. A physical
 * button mask on a later MOVE is not permission to start another contact. */
public final class CastMouseButtonState {
    public static final int CANCEL = -1;
    public static final int DOWN = 1;
    public static final int UP = 2;
    private int held;
    private int pendingRelease;

    @FunctionalInterface
    public interface Sender {
        boolean send(int action, int buttons, int changed);
    }

    public boolean deliver(int action, int changed, Sender sender) {
        if (action == CANCEL) {
            pendingRelease |= held;
            return flushReleases(sender);
        }
        boolean recovering = pendingRelease != 0;
        if (recovering && !flushReleases(sender)) return false;
        if (action == UP) {
            if (changed > 0 && Integer.bitCount(changed) == 1) pendingRelease |= held & changed;
            return flushReleases(sender);
        }
        if (action != DOWN) {
            if (!recovering) sender.send(action, held, 0);
            return true;
        }
        if (changed <= 0 || Integer.bitCount(changed) != 1) return true;
        int next = held | changed;
        if (next != held && sender.send(action, next, changed)) held = next;
        return true;
    }

    private boolean flushReleases(Sender sender) {
        for (int remaining = pendingRelease; remaining != 0; remaining &= remaining - 1) {
            int bit = Integer.lowestOneBit(remaining);
            int next = held & ~bit;
            if (sender.send(UP, next, bit)) {
                held = next;
                pendingRelease &= ~bit;
            }
        }
        return pendingRelease == 0;
    }
}
