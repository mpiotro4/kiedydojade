package pl.kiedydojade.adapter.logging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class MemoryLogBookTest {
    @Test
    void keepsTheNewestLinesAndFiltersByLevel() {
        var book = MemoryLogBook.installOnRootLogger(3);
        var log = LoggerFactory.getLogger("pl.kiedydojade.test.Sample");
        try {
            log.info("one");
            log.warn("two");
            log.error("three", new IllegalStateException("boom"));
            log.info("four");

            var all = book.recent("INFO", 10);
            assertEquals(3, all.size(), "capacity is 3: the oldest line is gone");
            assertEquals("four", all.get(0).message());
            assertTrue(all.get(1).message().startsWith("three") && all.get(1).message().contains("boom"));
            assertEquals("Sample", all.get(0).logger());

            var bad = book.recent("WARN", 10);
            assertEquals(2, bad.size());
            assertEquals("ERROR", bad.get(0).level());
        } finally {
            ((ch.qos.logback.classic.Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME))
                    .detachAppender(book);
        }
    }
}
