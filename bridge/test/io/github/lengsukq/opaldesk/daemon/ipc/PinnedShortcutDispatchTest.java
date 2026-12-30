package io.github.lengsukq.opaldesk.daemon.ipc;

import org.junit.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.*;
import static io.github.lengsukq.opaldesk.daemon.ipc.BridgeProtocol.*;

public class PinnedShortcutDispatchTest {
    @Test public void newCasesDoNotStealLegacyDeviceDispatch() throws Exception {
        String source = Files.readString(Path.of("src/io/github/lengsukq/opaldesk/daemon/ipc/BridgeBinderService.java"));
        Pattern labelsAndDispatch = Pattern.compile(
                "(?m)^ *case BridgeProtocol\\.(TX_[A-Z0-9_]+): *$|^ +return ([A-Za-z]+Transactions)\\.dispatch\\(");
        Matcher matches = labelsAndDispatch.matcher(source.substring(source.indexOf("case BridgeProtocol.TX_UPDATE_COMPOSITOR_CONFIG:")));
        List<String> pending = new ArrayList<>();
        Map<String, String> routes = new HashMap<>();
        while (matches.find()) {
            if (matches.group(1) != null) pending.add(matches.group(1));
            else {
                for (String label : pending) routes.put(label, matches.group(2));
                pending.clear();
            }
        }
        assertEquals("PinnedShortcutTransactions", routes.get("TX_PINNED_SHORTCUTS"));
        assertEquals("PinnedShortcutTransactions", routes.get("TX_OPEN_PINNED_SHORTCUT"));
        assertEquals(2L, routes.values().stream().filter("PinnedShortcutTransactions"::equals).count());
        for (String legacy : List.of("TX_UPDATE_COMPOSITOR_CONFIG", "TX_CLOSE_ALL_WINDOWS",
                "TX_SET_AUDIO_ROUTE_MODE", "TX_LAUNCH_EXTERNAL_DESKTOP", "TX_REQUEST_HOST_PHYSICAL_OFF",
                "TX_SET_MOUSE_TARGET", "TX_SET_DEX_IME_CONFIG", "TX_GET_SECONDARY_USER_APPS")) {
            assertEquals(legacy, "DeviceTransactions", routes.get(legacy));
        }
    }
    @Test public void legacyReadTransactionNeverQueriesAnotherLauncher() throws Exception {
        String dispatcher = Files.readString(Path.of("src/io/github/lengsukq/opaldesk/daemon/ipc/PinnedShortcutTransactions.java"));
        String adapter = Files.readString(Path.of("src/io/github/lengsukq/opaldesk/daemon/platform/AndroidPinnedShortcutHelper.java"));
        assertTrue(dispatcher.contains("reply.writeString(\"[]\")"));
        assertTrue(dispatcher.contains("reply.writeByteArray(new byte[0])"));
        assertFalse(dispatcher.contains("queryPinnedShortcuts"));
        assertFalse(dispatcher.contains("loadPinnedShortcutIcon"));
        assertFalse(adapter.contains("FLAG_MATCH_PINNED_BY_ANY_LAUNCHER"));
        assertFalse(adapter.contains("getShortcuts("));
    }

    @Test public void fixedShortcutTransactionsHaveDistinctWireContracts() {
        assertEquals(137, TX_PINNED_SHORTCUTS);
        assertEquals(138, TX_OPEN_PINNED_SHORTCUT);
        assertEquals(BridgeTransactionPolicy.CORE, BridgeTransactionPolicy.forCode(TX_PINNED_SHORTCUTS));
        assertEquals(BridgeTransactionPolicy.MAINTENANCE_ID, BridgeTransactionPolicy.forCode(TX_OPEN_PINNED_SHORTCUT));
    }
}
