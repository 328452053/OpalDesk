package io.github.lengsukq.opaldesk.input;

/** Owns only button edges accepted by the Cast transport queue. A physical
 * button mask on a later MOVE is not permission to start another contact. */
public final class CastMouseButtonState {
    public static final int CANCEL = -1;
    public static final int DOWN = 1;
    public static final int UP = 2;
    private int held;
    private boolean cancelling;

    @FunctionalInterface
    public interface Sender {
        boolean send(int action, int buttons, int changed);
    }

    public void deliver(int action, int changed, Sender sender) {
        if (action == CANCEL) {
            cancelling = true;
            releaseAll(sender);
            return;
        }
        if (cancelling) {
            releaseAll(sender);
            if (cancelling || action != DOWN) return;
        }
        if (action != DOWN && action != UP) {
            sender.send(action, held, 0);
            return;
        }
        if (changed <= 0 || Integer.bitCount(changed) != 1) return;
        int next = action == DOWN ? held | changed : held & ~changed;
        if (next != held && sender.send(action, next, changed)) held = next;
    }

    private void releaseAll(Sender sender) {
        for (int remaining = held; remaining != 0; remaining &= remaining - 1) {
            int bit = Integer.lowestOneBit(remaining);
            int next = held & ~bit;
            if (sender.send(UP, next, bit)) held = next;
        }
        cancelling = held != 0;
    }
}
