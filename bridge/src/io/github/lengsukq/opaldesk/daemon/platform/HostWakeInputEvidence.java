package io.github.lengsukq.opaldesk.daemon.platform;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Classifies only an eligible wake candidate, not coordinates, device IDs or ordinary keys. */
final class HostWakeInputEvidence {
    private HostWakeInputEvidence() {}

    static String classify(byte[] data, int offset, boolean touch, boolean volume) {
        if (offset < 0 || offset > data.length - DoubleTapWakeDetector.INPUT_EVENT_SIZE_64) return null;
        ByteBuffer event = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int type = event.getShort(offset + 16) & 0xffff;
        int code = event.getShort(offset + 18) & 0xffff;
        int value = event.getInt(offset + 20);
        if (type == DoubleTapWakeDetector.EV_KEY && value == 1) {
            if (touch && (code == DoubleTapWakeDetector.KEY_WAKEUP || code == DoubleTapWakeDetector.KEY_POWER)) {
                return "firmware_wake_key";
            }
            if (volume && (code == VolumeKeyWakeDetector.KEY_VOLUMEUP || code == VolumeKeyWakeDetector.KEY_VOLUMEDOWN)) {
                return "volume_key";
            }
            if (touch && code == DoubleTapWakeDetector.BTN_TOUCH) return "touch_contact";
        }
        if (touch && type == DoubleTapWakeDetector.EV_ABS &&
                code == DoubleTapWakeDetector.ABS_MT_TRACKING_ID && value >= 0) return "touch_contact";
        return null;
    }
}
