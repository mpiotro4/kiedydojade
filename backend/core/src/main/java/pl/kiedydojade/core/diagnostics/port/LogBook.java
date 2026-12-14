package pl.kiedydojade.core.diagnostics.port;

import java.time.Instant;
import java.util.List;

/** The application's own recent log lines, kept in memory for the diagnostics page. */
public interface LogBook {
    record Entry(Instant at, String level, String logger, String message) {}

    /** Newest first; only entries at {@code minLevel} (TRACE..ERROR) or more severe; at most {@code limit}. */
    List<Entry> recent(String minLevel, int limit);
}
