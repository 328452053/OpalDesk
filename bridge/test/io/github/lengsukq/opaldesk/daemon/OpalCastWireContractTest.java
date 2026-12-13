package io.github.lengsukq.opaldesk.daemon;

import io.github.lengsukq.opaldesk.daemon.stream.OpalCastProtocol;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

import static org.junit.Assert.*;

public class OpalCastWireContractTest {
    @Test public void sharedFrameBytesEncodeAndDecodeExactly() throws Exception {
        Path fixture = Path.of("shared/opalcast/test-vectors/frames.tsv");
        if (!Files.isRegularFile(fixture)) fixture = Path.of("..").resolve(fixture);
        int count = 0;
        for (String line : Files.readAllLines(fixture)) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] v = line.split("\t");
            assertEquals(6, v.length);
            int type = OpalCastProtocol.class.getField("TYPE_" + v[0]).getInt(null);
            assertEquals(Integer.parseInt(v[1]), type);
            int flags = Integer.parseInt(v[2]);
            long timestamp = Long.parseLong(v[3]);
            byte[] payload = v[4].equals("-") ? new byte[0] : Base64.getDecoder().decode(v[4]);
            byte[] golden = Base64.getDecoder().decode(v[5]);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            OpalCastProtocol.writeFrame(out, type, flags, timestamp, payload, 0, payload.length);
            assertArrayEquals(v[0], golden, out.toByteArray());
            ByteArrayInputStream input = new ByteArrayInputStream(golden);
            OpalCastProtocol.Frame frame = OpalCastProtocol.readFrame(input);
            assertNotNull(v[0], frame);
            assertEquals(type, frame.type);
            assertEquals(flags, frame.flags);
            assertEquals(timestamp, frame.timestampUs);
            assertArrayEquals(payload, frame.payload);
            assertNull(OpalCastProtocol.readFrame(input));
            ++count;
        }
        assertTrue(count > 0);
    }
}
