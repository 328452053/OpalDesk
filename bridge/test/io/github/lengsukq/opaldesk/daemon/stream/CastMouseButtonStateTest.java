package io.github.lengsukq.opaldesk.daemon.stream;

import io.github.lengsukq.opaldesk.input.CastMouseButtonState;
import io.github.lengsukq.opaldesk.input.CastUplinkQueue;
import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertFalse;

public class CastMouseButtonStateTest {
    @Test
    public void repeatCancellationAndPhysicalChordEdges() {
        CastMouseButtonState state = new CastMouseButtonState();
        List<String> sent = new ArrayList<>();
        CastMouseButtonState.Sender send = (action, buttons, changed) -> sent.add(action + ":" + buttons + ":" + changed);
        for (int i = 0; i < 100; i++) {
            sent.clear();
            state.deliver(1, 1, send);
            state.deliver(1, 1, send); // duplicate native DOWN and BUTTON_PRESS
            state.deliver(1, 2, send);
            state.deliver(-1, 0, send);
            state.deliver(2, 2, send); // late native release
            assertEquals(List.of("1:1:1", "1:3:2", "2:2:1", "2:0:2"), sent);
        }
    }

    @Test
    public void failedTerminalCannotReacquireMove() {
        CastMouseButtonState state = new CastMouseButtonState();
        List<String> sent = new ArrayList<>();
        CastMouseButtonState.Sender send = (action, buttons, changed) -> sent.add(action + ":" + buttons + ":" + changed);
        state.deliver(1, 1, send);
        state.deliver(-1, 0, (action, buttons, changed) -> false);
        state.deliver(0, 0, send); // release retry, no stale movement
        state.deliver(2, 1, send);
        assertEquals(List.of("1:1:1", "2:0:1"), sent);
    }

    @Test
    public void failedOrdinaryUpRecoversOnlyThatButtonWithoutExtendingItsDrag() {
        CastMouseButtonState state = new CastMouseButtonState();
        List<String> sent = new ArrayList<>();
        CastMouseButtonState.Sender send = (a, buttons, changed) -> sent.add(a + ":" + buttons + ":" + changed);
        state.deliver(1, 1, send);
        state.deliver(1, 2, send);
        assertFalse(state.deliver(2, 1, (a,b,c) -> false));
        assertTrue(state.deliver(0, 0, send));
        state.deliver(0, 0, send);
        state.deliver(1, 1, send);
        assertEquals(List.of("1:1:1", "1:3:2", "2:2:1", "0:2:0", "1:3:1"), sent);
    }

    @Test
    public void terminalAdmissionEvictsOneMoveButNeverAnotherEdge() {
        for (int i = 0; i < 100; i++) {
            ArrayBlockingQueue<Integer> full = new ArrayBlockingQueue<>(256);
            full.add(1);
            for (int j = 1; j < 256; j++) full.add(0);
            assertTrue(CastUplinkQueue.offer(full, 2, true, x -> x == 0));
            assertEquals(256, full.size());
            assertEquals(Integer.valueOf(1), full.peek());
            assertEquals(Integer.valueOf(2), new ArrayList<>(full).get(255));
            full.clear();
            for (int j = 0; j < 256; j++) full.add(1);
            assertFalse(CastUplinkQueue.offer(full, 2, true, x -> x == 0));
            assertEquals(256, full.size()); // caller explicitly disconnects to clear the owned remote contact
        }
        assertTrue(CastUplinkQueue.isDiscardableMove(0x23,new byte[]{0}));
        assertTrue(CastUplinkQueue.isDiscardableMove(0x24,new byte[]{2}));
        assertFalse(CastUplinkQueue.isDiscardableMove(0x23,new byte[]{2}));
        assertTrue(CastUplinkQueue.isMouseRelease(0x23,new byte[]{2}));
    }
}
