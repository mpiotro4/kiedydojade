package pl.kiedydojade.adapter.web.heatmap;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.function.UnaryOperator;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import pl.kiedydojade.adapter.web.Params;
import pl.kiedydojade.core.heatmap.service.HeatmapService;
import pl.kiedydojade.domain.heatmap.HeatFilter;

/**
 * The one reading of {@code /api/segments/heat}'s parameters, so the controller and {@link UsualHeatmapFilter} cannot
 * disagree on what a request asks for. A parameter left out or blank has its default.
 *
 * <p>{@code from}, {@code to}: service days, both inclusive (default: the 28 days up to today). {@code days}: weekday,
 * saturday, sunday or all (default weekday). {@code slot_from}, {@code slot_to}: half hours of the day, 0 to 48, the
 * end exclusive (default 14 to 18: 7:00 to 9:00). {@code line}: one line (default all); whether it is collected is the
 * controller's to check.
 */
final class HeatParams {
    /** The longest period one request may pool. */
    static final int MAX_DAYS = 92;
    private static final List<String> DAYS = List.of("weekday", "saturday", "sunday", "all");

    private HeatParams() {}

    /** @param param a parameter's value by name, null when not given */
    static HeatFilter filter(UnaryOperator<String> param, LocalDate today) {
        String to = param.apply("to");
        String from = param.apply("from");
        LocalDate last = Params.blank(to) ? today : Params.date(to);
        LocalDate first = Params.blank(from) ? last.minusDays(HeatmapService.USUAL_DAYS - 1) : Params.date(from);
        if (last.isBefore(first) || ChronoUnit.DAYS.between(first, last) >= MAX_DAYS) {
            throw bad("from must not be after to, and the period at most " + MAX_DAYS + " days");
        }
        String days = Params.blank(param.apply("days")) ? "weekday" : param.apply("days");
        if (!DAYS.contains(days)) {
            throw bad("days must be one of " + DAYS);
        }
        int slotFrom = slot(param.apply("slot_from"), HeatmapService.USUAL_SLOT_FROM);
        int slotTo = slot(param.apply("slot_to"), HeatmapService.USUAL_SLOT_TO);
        if (slotFrom < 0 || slotTo > 48 || slotFrom >= slotTo) {
            throw bad("slots must be 0 <= slot_from < slot_to <= 48");
        }
        String line = param.apply("line");
        return new HeatFilter(first, last.plusDays(1), days.equals("all") ? null : days, slotFrom, slotTo,
                Params.blank(line) ? null : line);
    }

    private static int slot(String value, int usual) {
        if (Params.blank(value)) {
            return usual;
        }
        try {
            return Integer.parseInt(value.strip());
        } catch (NumberFormatException e) {
            throw bad("slot_from and slot_to must be whole numbers");
        }
    }

    static ResponseStatusException bad(String why) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, why);
    }
}
