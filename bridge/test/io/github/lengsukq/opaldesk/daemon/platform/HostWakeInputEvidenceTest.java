package io.github.lengsukq.opaldesk.daemon.platform;

import org.junit.Test;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import static org.junit.Assert.*;

public class HostWakeInputEvidenceTest {
    private static byte[] records(int... typesCodesValues) {
        byte[] data = new byte[typesCodesValues.length / 3 * 24];
        ByteBuffer buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < typesCodesValues.length; i += 3) {
            int offset = i / 3 * 24;
            buffer.putShort(offset + 16, (short) typesCodesValues[i]);
            buffer.putShort(offset + 18, (short) typesCodesValues[i + 1]);
            buffer.putInt(offset + 20, typesCodesValues[i + 2]);
        }
        return data;
    }

    @Test public void candidateOnlyLogsClassNotCoordinatesOrOtherKeys() {
        byte[] data = records(3, 0, 551, 1, 30, 1, 1, 330, 1, 1, 143, 1, 1, 115, 1);
        assertNull(HostWakeInputEvidence.classify(data, 0, true, true));
        assertNull(HostWakeInputEvidence.classify(data, 24, true, true));
        assertEquals("touch_contact", HostWakeInputEvidence.classify(data, 48, true, false));
        assertEquals("firmware_wake_key", HostWakeInputEvidence.classify(data, 72, true, false));
        assertEquals("volume_key", HostWakeInputEvidence.classify(data, 96, false, true));
        assertNull(HostWakeInputEvidence.classify(data, 96, true, false));
    }

    @Test public void noCandidateOnReleaseOrMalformedOffset() {
        byte[] data = records(3, 57, -1, 1, 115, 0, 3, 57, 99);
        assertNull(HostWakeInputEvidence.classify(data, 0, true, false));
        assertNull(HostWakeInputEvidence.classify(data, 24, false, true));
        assertEquals("touch_contact", HostWakeInputEvidence.classify(data, 48, true, false));
        assertNull(HostWakeInputEvidence.classify(data, 49, true, true));
        assertNull(HostWakeInputEvidence.classify(data, -1, true, true));
    }
}
