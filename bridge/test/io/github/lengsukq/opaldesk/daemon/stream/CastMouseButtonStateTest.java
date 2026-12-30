package io.github.lengsukq.opaldesk.daemon.stream;

import io.github.lengsukq.opaldesk.input.CastMouseButtonState;
import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.assertEquals;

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
}
