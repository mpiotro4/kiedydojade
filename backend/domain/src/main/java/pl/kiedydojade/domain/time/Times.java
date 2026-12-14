package pl.kiedydojade.domain.time;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import pl.kiedydojade.domain.enums.TimeFormat;

/** Time arithmetic at microsecond precision, as the Python reference does it. */
public final class Times {
    /** Local time of the city: shown on the page and used to decide which service day it is. */
    public static final ZoneId LOCAL = ZoneId.of("Europe/Warsaw");

    private static final DateTimeFormatter HM = TimeFormat.HOURS_MINUTES.formatter();
    private static final DateTimeFormatter HMS = TimeFormat.HOURS_MINUTES_SECONDS.formatter();

    private Times() {}

    public static ZonedDateTime local(Instant t) {
        return t.atZone(LOCAL);
    }

    public static String hm(Instant t) {
        return HM.format(local(t));
    }

    public static String hms(Instant t) {
        return HMS.format(local(t));
    }

    public static long micros(Instant a, Instant b) {
        return ChronoUnit.MICROS.between(a, b);
    }

    /** a + (b - a) * f, rounded to the microsecond. */
    public static Instant lerp(Instant a, Instant b, double f) {
        return a.plus(Math.round(Math.rint(micros(a, b) * f)), ChronoUnit.MICROS);
    }

    public static double seconds(Instant from, Instant to) {
        return micros(from, to) / 1e6;
    }

    public static double minutes(Instant from, Instant to) {
        return seconds(from, to) / 60;
    }

    public static Duration minutes(double m) {
        return Duration.ofNanos(Math.round(m * 60e9));
    }
}
