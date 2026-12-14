package pl.kiedydojade.adapter.web;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import pl.kiedydojade.domain.time.Times;

/** Parsing of request parameters shared by the controllers; a bad value is a 400. */
public final class Params {
    private Params() {}

    /** An ISO date-time; without an offset it is the city's local time (what {@code <input type="datetime-local">} sends). */
    public static Instant time(String time) {
        try {
            return OffsetDateTime.parse(time).toInstant();
        } catch (DateTimeParseException e) {
            try {
                return LocalDateTime.parse(time).atZone(Times.LOCAL).toInstant();
            } catch (DateTimeParseException e2) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "bad time: " + time);
            }
        }
    }

    public static LocalDate date(String date) {
        try {
            return LocalDate.parse(date);
        } catch (DateTimeParseException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "bad date: " + date);
        }
    }

    public static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
