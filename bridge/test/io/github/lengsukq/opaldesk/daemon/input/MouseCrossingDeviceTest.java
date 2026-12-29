package io.github.lengsukq.opaldesk.daemon.input;

import android.view.InputDevice;
import android.view.MotionEvent;
import io.github.lengsukq.opaldesk.input.MouseCrossing;
import org.junit.Test;

import static org.junit.Assert.*;

public class MouseCrossingDeviceTest {
    // Android may group a cursor and a non-alphabetic auxiliary interface under one device ID.
    static final int SOURCES = InputDevice.SOURCE_KEYBOARD | InputDevice.SOURCE_DPAD
            | InputDevice.SOURCE_MOUSE | InputDevice.SOURCE_JOYSTICK;

    private static MouseCrossing.Axes pointer() {
        MouseCrossing.Axes axes = new MouseCrossing.Axes();
        axes.add(InputDevice.SOURCE_MOUSE, MotionEvent.AXIS_X, 0, 2559);
        axes.add(InputDevice.SOURCE_MOUSE, MotionEvent.AXIS_Y, 0, 1439);
        axes.add(InputDevice.SOURCE_MOUSE, MotionEvent.AXIS_VSCROLL, -1, 1);
        return axes;
    }

    static MouseCrossing.Axes auxiliaryMouse() {
        MouseCrossing.Axes axes = pointer();
        axes.add(InputDevice.SOURCE_JOYSTICK, MotionEvent.AXIS_GENERIC_1, 0, 1);
        return axes;
    }

    private static boolean offered(MouseCrossing.Axes axes) {
        return MouseCrossing.dedicated("Bluetooth Mouse", SOURCES, 1, false, true, axes);
    }

    @Test public void mouseWithSingleNormalizedAuxiliaryAxisCanBeSelected() {
        assertEquals(0x1002313, SOURCES);
        assertTrue(offered(auxiliaryMouse()));
        assertFalse(offered(null));
        assertFalse(offered(pointer()));
        MouseCrossing.Axes noPointer = new MouseCrossing.Axes();
        noPointer.add(InputDevice.SOURCE_JOYSTICK, MotionEvent.AXIS_GENERIC_1, 0, 1);
        assertFalse(offered(noPointer));
    }

    @Test public void stickHatExtraAxisOrDifferentRangeDisqualifiesTheDevice() {
        for (int axis : new int[] { MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_HAT_X,
                MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_GENERIC_2 }) {
            MouseCrossing.Axes axes = pointer();
            axes.add(InputDevice.SOURCE_JOYSTICK, axis, 0, 1);
            assertFalse(offered(axes));
            axes.add(InputDevice.SOURCE_JOYSTICK, MotionEvent.AXIS_GENERIC_1, 0, 1);
            assertFalse(offered(axes));
        }
        MouseCrossing.Axes axes = auxiliaryMouse();
        axes.add(InputDevice.SOURCE_JOYSTICK, MotionEvent.AXIS_X, -1, 1);
        assertFalse(offered(axes));
        axes = pointer();
        axes.add(InputDevice.SOURCE_JOYSTICK, MotionEvent.AXIS_GENERIC_1, -1, 1);
        assertFalse(offered(axes));
    }

    @Test public void auxiliaryAxisCannotOverrideOtherExclusions() {
        MouseCrossing.Axes axes = auxiliaryMouse();
        for (int source : new int[] { InputDevice.SOURCE_GAMEPAD, InputDevice.SOURCE_TOUCHPAD,
                InputDevice.SOURCE_STYLUS, InputDevice.SOURCE_TOUCHSCREEN }) {
            assertFalse(MouseCrossing.dedicated("Mouse", SOURCES | source, 1, false, true, axes));
        }
        assertFalse(MouseCrossing.dedicated("Mouse", SOURCES, 2, false, true, axes));
        assertFalse(MouseCrossing.dedicated("Mouse", SOURCES, 1, true, true, axes));
        assertFalse(MouseCrossing.dedicated("Mouse", SOURCES, 1, false, false, axes));
    }
}
