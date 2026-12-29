package io.github.lengsukq.opaldesk.daemon.ipc;

import io.github.lengsukq.opaldesk.input.MouseCrossing;
import org.junit.Test;
import static org.junit.Assert.*;

public class GlobalMouseCrossingTransactionTest {
    @Test public void startAcceptsOnlyCompleteGeometry() {
        for (int bytes = 0; bytes <= 32; bytes++) {
            assertEquals(bytes == 24,
                    GlobalMouseCrossingTransaction.validPayloadSize(MouseCrossing.GLOBAL_START, bytes));
        }
    }

    @Test public void stopAndStatusHaveNoPayloadAndUnknownCommandsAreRejected() {
        for (int bytes = 0; bytes <= 32; bytes++) {
            assertEquals(bytes == 0,
                    GlobalMouseCrossingTransaction.validPayloadSize(MouseCrossing.GLOBAL_STATUS, bytes));
            assertEquals(bytes == 0,
                    GlobalMouseCrossingTransaction.validPayloadSize(MouseCrossing.GLOBAL_STOP, bytes));
            assertFalse(GlobalMouseCrossingTransaction.validPayloadSize(3, bytes));
        }
    }
}
