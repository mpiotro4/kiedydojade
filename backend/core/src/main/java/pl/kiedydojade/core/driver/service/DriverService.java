package pl.kiedydojade.core.driver.service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.springframework.stereotype.Service;
import pl.kiedydojade.core.config.KiedyProperties;
import pl.kiedydojade.core.driver.port.DriverTimetable;
import pl.kiedydojade.domain.enums.Precision;
import pl.kiedydojade.domain.geo.Polyline;
import pl.kiedydojade.domain.time.Times;
import pl.kiedydojade.domain.timetable.Timetable;
import pl.kiedydojade.domain.timetable.Trip;

/** What the driver app downloads: the brigades to choose from, and one brigade's whole day to drive without a connection. */
@Service
public class DriverService {
    private final DriverTimetable timetable;
    private final KiedyProperties props;
    private final Clock clock;

    public DriverService(DriverTimetable timetable, KiedyProperties props, Clock clock) {
        this.timetable = timetable;
        this.props = props;
        this.clock = clock;
    }

    /** {@code line}: blank for the first collected one; {@code day}: {@code null} for today. */
    public DriverJson.Brigades brigades(String line, LocalDate day) {
        String l = line == null || line.isBlank() ? props.lines().getFirst() : line;
        LocalDate d = orToday(day);
        var brigades = timetable.brigades(l, d).stream().map(b -> new DriverJson.BrigadeOption(b.brigade(),
                b.start().getEpochSecond(), b.end().getEpochSecond(), b.trips())).toList();
        return new DriverJson.Brigades(props.lines(), l, d.toString(), brigades);
    }

    /** Empty if the line has no such brigade on that day. {@code day}: {@code null} for today. */
    public Optional<DriverJson.Day> day(String line, String brigade, LocalDate day) {
        LocalDate d = orToday(day);
        Timetable t = timetable.day(line, brigade, d);
        List<Trip> trips = t.brigadeTrips(line, brigade);
        if (trips.isEmpty()) {
            return Optional.empty();
        }
        Map<String, List<double[]>> shapes = new TreeMap<>();
        for (Trip trip : trips) {
            shapes.computeIfAbsent(trip.shapeId(), id -> points(t.shapes().get(id)));
        }
        return Optional.of(new DriverJson.Day(line, brigade, d.toString(), trips.stream().map(DriverService::trip).toList(),
                shapes));
    }

    private static DriverJson.Trip trip(Trip t) {
        return new DriverJson.Trip(t.tripId(), t.headsign(), t.variant(), t.shapeId(), t.stops().stream()
                .map(s -> new DriverJson.Stop(s.seq(), s.stopId(), s.name(), s.lat(), s.lon(), s.arr().getEpochSecond(),
                        s.dep().getEpochSecond(), Precision.TENTH.round(s.alongM()), s.requestStop()))
                .toList());
    }

    private static List<double[]> points(Polyline shape) {
        List<double[]> latLons = shape.latLons();
        double[] along = shape.alongM();
        List<double[]> out = new ArrayList<>(along.length);
        for (int i = 0; i < along.length; i++) {
            out.add(new double[] {round6(latLons.get(i)[0]), round6(latLons.get(i)[1]), Precision.TENTH.round(along[i])});
        }
        return out;
    }

    /** 6 decimals are 0.1 m; more would only make the answer longer. */
    private static double round6(double degrees) {
        return Math.round(degrees * 1e6) / 1e6;
    }

    private LocalDate orToday(LocalDate day) {
        return day == null ? Times.local(clock.instant()).toLocalDate() : day;
    }
}
