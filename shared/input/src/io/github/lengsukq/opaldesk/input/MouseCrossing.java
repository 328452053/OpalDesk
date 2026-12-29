package io.github.lengsukq.opaldesk.input;

import java.util.Locale;

/** No persisted device identifiers, event stream, key codes or touch data in this protocol. */
public final class MouseCrossing {
    private MouseCrossing() {}

    // Otherwise the request is the nonnegative *source* display. The peer cannot choose a destination.
    public static final int VERIFY = -1;
    public static final int CLEAR = -2;

    // Separate global-monitor transaction. Result is the verified display plus one, or zero.
    public static final int GLOBAL_STOP = 0;
    public static final int GLOBAL_START = 1;
    public static final int GLOBAL_STATUS = 2;
    public static final int GLOBAL_POSITION = 3;

    /** Android InputDevice constants. A combined keyboard/touchpad/pen must keep its original target. */
    private static final int MOUSE = 0x2002, TOUCHPAD = 0x100008, TOUCH = 0x1002, STYLUS = 0x4002,
            JOYSTICK = 0x1000010, GAMEPAD = 0x401, ALPHABETIC = 2;

    public static boolean dedicated(String name, int sources, int keyboardType, boolean virtual, boolean external) {
        return dedicated(name, sources, keyboardType, virtual, external, null);
    }

    /**
     * Android may group a wheel mouse with a non-alphabetic interface reporting a
     * single generic axis. A source mask alone cannot distinguish this from a stick.
     * Use MotionRange metadata only. No input samples or device names are needed.
     */
    public static final class Axes {
        // Android MotionEvent axis constants.
        private static final int X = 0, Y = 1, VSCROLL = 9, GENERIC_1 = 32;
        private boolean x, y, wheel, auxiliary, rejected;

        public void add(int source, int axis, float min, float max) {
            if (source == MOUSE) {
                if (axis == X && max > min) x = true;
                if (axis == Y && max > min) y = true;
                if (axis == VSCROLL && min < 0 && max > 0) wheel = true;
            } else if (source == JOYSTICK && axis == GENERIC_1 && min == 0 && max == 1 && !auxiliary) {
                auxiliary = true;
            } else {
                rejected = true;
            }
        }

        private boolean wheelMouseWithAuxiliaryAxis() {
            return x && y && wheel && auxiliary && !rejected;
        }
    }

    public static boolean dedicated(String name, int sources, int keyboardType, boolean virtual, boolean external,
            Axes axes) {
        if (!external || virtual || keyboardType == ALPHABETIC || (sources & MOUSE) != MOUSE
                || (sources & TOUCHPAD) == TOUCHPAD || (sources & TOUCH) == TOUCH
                || (sources & STYLUS) == STYLUS || (sources & GAMEPAD) == GAMEPAD
                || name == null || name.isEmpty()) return false;
        if ((sources & JOYSTICK) == JOYSTICK && (axes == null || !axes.wheelMouseWithAuxiliaryAxis())) return false;
        String label = name.toLowerCase(Locale.ROOT);
        return !label.startsWith("opaldesk virtual") && !label.contains("touchpad")
                && !label.contains("trackpad") && !label.contains("stylus") && !label.contains(" pen")
                && !label.contains("m-pencil") && !label.contains("consumer control")
                && !label.contains("system control") && !label.contains("system multi axis");
    }
}
