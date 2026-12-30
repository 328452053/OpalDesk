package io.github.lengsukq.opaldesk.input;

import java.util.concurrent.BlockingQueue;

/** A terminal mouse edge must not be starved by lossy pointer motion.
 * Never evict a key, button, touch topology change, or application message. */
public final class CastUplinkQueue {
    private static final int TYPE_INPUT_MOUSE = 0x23;
    private static final int TYPE_INPUT_TOUCH = 0x24;
    private static final int MOUSE_MOVE_ABS = 0;
    private static final int TOUCH_MOVE = 2;

    private CastUplinkQueue() {}

    public static boolean isMouseRelease(int type, byte[] payload) {
        return type == TYPE_INPUT_MOUSE && payload.length > 0 && payload[0] == CastMouseButtonState.UP;
    }

    public static boolean isDiscardableMove(int type, byte[] payload) {
        return payload.length > 0 && ((type == TYPE_INPUT_MOUSE && payload[0] == MOUSE_MOVE_ABS)
                || (type == TYPE_INPUT_TOUCH && payload[0] == TOUCH_MOVE));
    }

    @FunctionalInterface
    public interface Replaceable<T> { boolean test(T value); }
    @FunctionalInterface
    public interface Removed<T> { void accept(T value); }

    public static <T> boolean offer(BlockingQueue<T> queue, T frame, boolean terminal, Replaceable<T> replaceable) {
        return offer(queue, frame, terminal, replaceable, null);
    }

    public static <T> boolean offer(BlockingQueue<T> queue, T frame, boolean terminal, Replaceable<T> replaceable, Removed<T> removed) {
        if (queue.offer(frame)) return true;
        if (!terminal) return false;
        for (T pending : queue) {
            if (replaceable.test(pending) && queue.remove(pending)) {
                if (removed != null) removed.accept(pending);
                return queue.offer(frame);
            }
        }
        return queue.offer(frame);
    }
}
