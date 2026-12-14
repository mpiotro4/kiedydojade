package pl.kiedydojade.adapter.logging;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.AppenderBase;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.LoggerFactory;
import pl.kiedydojade.core.diagnostics.port.LogBook;

/** A Logback appender that keeps the last lines of the application's log in memory. */
public final class MemoryLogBook extends AppenderBase<ILoggingEvent> implements LogBook {
    private static final int MAX_STACK_CHARS = 2000;

    private final int capacity;
    private final ArrayDeque<Held> held = new ArrayDeque<>();

    private record Held(Level level, Entry entry) {}

    public MemoryLogBook(int capacity) {
        this.capacity = capacity;
    }

    /** Starts collecting everything the application logs (DEBUG lines too, where the logger level lets them through). */
    public static MemoryLogBook installOnRootLogger(int capacity) {
        var book = new MemoryLogBook(capacity);
        var root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        book.setContext(root.getLoggerContext());
        book.setName("memory-log-book");
        book.start();
        root.addAppender(book);
        return book;
    }

    @Override
    protected void append(ILoggingEvent e) {
        String message = e.getFormattedMessage();
        if (e.getThrowableProxy() != null) {
            String stack = ThrowableProxyUtil.asString(e.getThrowableProxy());
            message += "\n" + (stack.length() > MAX_STACK_CHARS ? stack.substring(0, MAX_STACK_CHARS) + "…" : stack);
        }
        var entry = new Entry(Instant.ofEpochMilli(e.getTimeStamp()), e.getLevel().toString(), shorten(e.getLoggerName()),
                message);
        synchronized (held) {
            held.addFirst(new Held(e.getLevel(), entry));
            if (held.size() > capacity) {
                held.removeLast();
            }
        }
    }

    private static String shorten(String logger) {
        int i = logger.lastIndexOf('.');
        return i < 0 ? logger : logger.substring(i + 1);
    }

    @Override
    public List<Entry> recent(String minLevel, int limit) {
        Level min = Level.toLevel(minLevel, Level.INFO);
        List<Entry> out = new ArrayList<>();
        synchronized (held) {
            for (Held h : held) {
                if (h.level().isGreaterOrEqual(min)) {
                    out.add(h.entry());
                    if (out.size() >= limit) {
                        break;
                    }
                }
            }
        }
        return out;
    }
}
