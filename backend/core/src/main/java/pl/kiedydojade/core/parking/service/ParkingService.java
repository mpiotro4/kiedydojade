package pl.kiedydojade.core.parking.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Service;
import pl.kiedydojade.core.parking.service.ParkingJson.Chart;
import pl.kiedydojade.core.parking.service.ParkingJson.Lot;
import pl.kiedydojade.core.parking.service.ParkingJson.Point;
import pl.kiedydojade.core.parking.service.ParkingJson.ProfilePoint;
import pl.kiedydojade.domain.enums.Precision;
import pl.kiedydojade.domain.time.Times;
import pl.kiedydojade.core.parking.port.ParkingStore;

/** What the parking page shows: free spaces now, today's course, and the typical course on a chosen weekday. */
@Service
public class ParkingService {
    private static final int BUCKET_MIN = 15;

    private final ParkingStore store;
    private final Clock clock;

    public ParkingService(ParkingStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    public List<Lot> lots() {
        Instant now = clock.instant();
        return store.latest().stream().map(l -> new Lot(l.spot().id(), l.spot().name(), l.spot().capacity(),
                l.spot().lat(), l.spot().lon(), l.spot().free(), Times.hms(l.at()),
                now.getEpochSecond() - l.at().getEpochSecond() > 15 * 60)).toList();
    }

    /**
     * {@code date}: the day whose real course is overlaid, {@code null} for today. {@code weekday}: 1 = Monday..7,
     * {@code null} for the weekday of {@code date}. Empty when the car park is unknown.
     */
    public Optional<Chart> chart(String lot, Integer weekday, LocalDate date) {
        var info = store.latest().stream().filter(l -> l.spot().id().equals(lot)).findFirst();
        if (info.isEmpty()) {
            return Optional.empty();
        }
        LocalDate day = date == null ? Times.local(clock.instant()).toLocalDate() : date;
        int dow = weekday != null ? weekday : day.getDayOfWeek().getValue();
        var profile = store.profile(lot, dow, BUCKET_MIN).stream()
                .map(p -> new ProfilePoint(p.minuteOfDay(), Precision.TENTH.round(p.avgFree()), Precision.TENTH.round(p.p10()), Precision.TENTH.round(p.p90()),
                        p.samples())).toList();
        List<Point> real = List.of();
        if (day.getDayOfWeek().getValue() == dow) {
            var from = day.atStartOfDay(Times.LOCAL).toInstant();
            real = store.samples(lot, from, day.plusDays(1).atStartOfDay(Times.LOCAL).toInstant()).stream()
                    .map(s -> {
                        var t = Times.local(s.at());
                        return new Point(t.getHour() * 60 + t.getMinute(), s.free());
                    }).toList();
        }
        var spot = info.get().spot();
        return Optional.of(new Chart(lot, spot.name(), spot.capacity(), dow,
                java.time.DayOfWeek.of(dow).getDisplayName(TextStyle.FULL, Locale.forLanguageTag("pl")), day.toString(),
                store.daysOf(lot, dow), BUCKET_MIN, profile, real));
    }

}
