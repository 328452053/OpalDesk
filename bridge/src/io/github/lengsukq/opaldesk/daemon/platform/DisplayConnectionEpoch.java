package io.github.lengsukq.opaldesk.daemon.platform;

import java.util.HashMap;
import java.util.Map;

/** Opaque process-local token for one attachment, never the persistent Android panel identity. */
final class DisplayConnectionEpoch {
    private static final class Entry {
        final String panel, token;
        Entry(String panel, String token) { this.panel = panel; this.token = token; }
    }
    private final Map<Integer, Entry> entries = new HashMap<>();
    private long generation;

    synchronized String token(int id, String panel) {
        if (id <= 0 || panel == null || panel.isEmpty()) return null;
        Entry entry = entries.get(id);
        if (entry == null || !entry.panel.equals(panel)) {
            entry = new Entry(panel, Long.toString(++generation));
            entries.put(id, entry);
        }
        return entry.token;
    }

    synchronized void invalidate(int id) { entries.remove(id); }
}
