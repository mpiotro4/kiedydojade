package pl.kiedydojade.domain.enums;

import java.time.format.DateTimeFormatter;

/** The date and time patterns used across the app: the city API's timestamps and what the pages show. */
public enum TimeFormat {
    HOURS_MINUTES("HH:mm"),
    HOURS_MINUTES_SECONDS("HH:mm:ss"),
    /** The city API's timestamps, and the full local time on the pages. */
    DATE_TIME("yyyy-MM-dd HH:mm:ss"),
    /** What {@code <input type="datetime-local">} takes. */
    DATE_TIME_INPUT("yyyy-MM-dd'T'HH:mm");

    private final String pattern;
    private final DateTimeFormatter formatter;

    TimeFormat(String pattern) {
        this.pattern = pattern;
        this.formatter = DateTimeFormatter.ofPattern(pattern);
    }

    public String pattern() {
        return pattern;
    }

    public DateTimeFormatter formatter() {
        return formatter;
    }
}
