package pl.kiedydojade.adapter.gtfs;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import pl.kiedydojade.domain.enums.GtfsFile;
import pl.kiedydojade.domain.geo.Polyline;
import pl.kiedydojade.domain.timetable.StopTime;
import pl.kiedydojade.domain.timetable.Timetable;
import pl.kiedydojade.domain.time.Times;
import pl.kiedydojade.domain.timetable.Trip;
import pl.kiedydojade.core.timetable.port.TimetableSource;

/**
 * Loads the timetable of the configured lines from the GTFS .txt files. The full feed is ~600 MB (stop_times
 * alone is 528 MB), so the files are streamed and only our lines are kept.
 */
public final class GtfsTimetableSource implements TimetableSource {
    private static final Logger log = LoggerFactory.getLogger(GtfsTimetableSource.class);
    private static final DateTimeFormatter YMD = DateTimeFormatter.BASIC_ISO_DATE;

    private final Path dir;
    private final Set<String> lines;

    public GtfsTimetableSource(Path dir, List<String> lines) {
        this.dir = dir;
        this.lines = Set.copyOf(lines);
    }

    /** Yesterday + today: trips of yesterday's service date can run past midnight. */
    @Override
    public Timetable forDay(LocalDate day) {
        Timetable tt = loadDay(day);
        try {
            tt = loadDay(day.minusDays(1)).merge(tt);
        } catch (RuntimeException e) {   // the feed may start today
            log.info("No previous-day timetable: {}", e.toString());
        }
        return tt;
    }

    @Override
    public Timetable ofDay(LocalDate day) {
        return loadDay(day);
    }

    Timetable loadDay(LocalDate day) {
        long t0 = System.nanoTime();
        log.info("Reading GTFS for lines {} on {}", lines, day);
        Set<String> services = activeServices(dir, day);

        record TripRow(String line, String serviceId, String brigade, String directionId, String headsign, String variant,
                       String shapeId) {}
        Map<String, TripRow> trips = new LinkedHashMap<>();
        Csv.read(dir.resolve(GtfsFile.TRIPS.fileName()), r -> {
            if (lines.contains(r.get("route_id")) && services.contains(r.get("service_id"))) {
                trips.put(r.get("trip_id"), new TripRow(r.get("route_id"), r.get("service_id"), r.get("block_short_name"),
                        r.get("direction_id"), r.get("trip_headsign"), r.get("variant_code"), r.get("shape_id")));
            }
        });
        if (trips.isEmpty()) {
            log.warn("GTFS has no trips for lines {} on {}", lines, day);
        }

        // stops.txt is small (a few thousand rows): read it once, so every StopTime shares the same stop id and name
        // strings and stop_times can be turned into StopTime objects row by row, without an intermediate copy
        record StopRow(String id, String name, double lat, double lon) {}
        Map<String, StopRow> stops = new HashMap<>();
        Csv.read(dir.resolve(GtfsFile.STOPS.fileName()), r -> {
            String id = r.get("stop_id").intern();
            stops.put(id, new StopRow(id, (r.get("stop_name") + " " + r.get("stop_code")).strip().intern(),
                    Double.parseDouble(r.get("stop_lat")), Double.parseDouble(r.get("stop_lon"))));
        });

        Instant origin = serviceDayOrigin(day);
        Map<String, Instant> instants = new HashMap<>();   // the same clock time recurs on many trips: one Instant each
        Map<String, ArrayList<StopTime>> stopTimes = new HashMap<>();
        Csv.read(dir.resolve(GtfsFile.STOP_TIMES.fileName()), trips::containsKey, r -> {
            String along = r.get("shape_dist_traveled");
            StopRow s = stops.get(r.get("stop_id"));
            stopTimes.computeIfAbsent(r.get("trip_id"), k -> new ArrayList<>(40)).add(new StopTime(
                    Integer.parseInt(r.get("stop_sequence")), s.id(), s.name(), s.lat(), s.lon(),
                    instants.computeIfAbsent(r.get("arrival_time"), h -> origin.plusSeconds(gtfsSeconds(h))),
                    instants.computeIfAbsent(r.get("departure_time"), h -> origin.plusSeconds(gtfsSeconds(h))),
                    (along.isEmpty() ? 0.0 : Double.parseDouble(along)) * 1000, "3".equals(r.get("pickup_type", "0"))));
        });

        Set<String> shapeIds = new HashSet<>();
        trips.values().forEach(t -> shapeIds.add(t.shapeId()));
        Map<String, List<double[]>> shapePts = new HashMap<>();   // {seq, lat, lon, along_m}
        Csv.read(dir.resolve(GtfsFile.SHAPES.fileName()), shapeIds::contains, r ->
                shapePts.computeIfAbsent(r.get("shape_id"), k -> new ArrayList<>()).add(new double[] {
                        Integer.parseInt(r.get("shape_pt_sequence")), Double.parseDouble(r.get("shape_pt_lat")),
                        Double.parseDouble(r.get("shape_pt_lon")), Double.parseDouble(r.get("shape_dist_traveled")) * 1000}));
        Map<String, Polyline> shapes = new HashMap<>();
        shapePts.forEach((id, pts) -> {
            pts.sort(Comparator.comparingDouble(p -> p[0]));
            shapes.put(id, new Polyline(pts.stream().map(p -> new double[] {p[1], p[2]}).toList(),
                    pts.stream().mapToDouble(p -> p[3]).toArray()));
        });

        List<Trip> out = new ArrayList<>();
        trips.forEach((tripId, t) -> {
            ArrayList<StopTime> sts = stopTimes.remove(tripId);   // removed: the list moves into the Trip, the map shrinks
            if (sts == null || sts.size() < 2) {
                return;
            }
            sts.sort(Comparator.comparingInt(StopTime::seq));
            sts.trimToSize();
            out.add(new Trip(tripId, t.line(), day, t.serviceId(), t.brigade(), t.directionId(),
                    t.headsign(), t.variant(), t.shapeId(), sts));
        });
        log.info("GTFS {}: {} trips, {} shapes, read in {} ms", day, out.size(), shapes.size(),
                (System.nanoTime() - t0) / 1_000_000);
        return new Timetable(out, shapes);
    }

    /** '25:10:00' to seconds: GTFS allows hours of 24 and more for trips past midnight. */
    static long gtfsSeconds(String hms) {
        String[] p = hms.strip().split(":");
        return Long.parseLong(p[0]) * 3600 + Long.parseLong(p[1]) * 60 + Long.parseLong(p[2]);
    }

    /** GTFS reference point of a service day: noon local time minus 12 hours (correct on DST days). */
    static Instant serviceDayOrigin(LocalDate day) {
        return day.atTime(12, 0).atZone(Times.LOCAL).toInstant().minus(Duration.ofHours(12));
    }

    /** The service_ids of the feed in {@code dir} that run on that day. */
    static Set<String> activeServices(Path dir, LocalDate day) {
        String ymd = YMD.format(day);
        Set<String> active = new HashSet<>();
        Path calendar = dir.resolve(GtfsFile.CALENDAR.fileName());
        if (Files.exists(calendar)) {
            String weekday = day.getDayOfWeek().name().toLowerCase();   // monday ... sunday
            Csv.read(calendar, r -> {
                if (r.get("start_date").compareTo(ymd) <= 0 && ymd.compareTo(r.get("end_date")) <= 0
                        && "1".equals(r.get(weekday))) {
                    active.add(r.get("service_id"));
                }
            });
        }
        Csv.read(dir.resolve(GtfsFile.CALENDAR_DATES.fileName()), r -> {
            if (r.get("date").equals(ymd)) {
                if (r.get("exception_type").equals("1")) {
                    active.add(r.get("service_id"));
                } else {
                    active.remove(r.get("service_id"));
                }
            }
        });
        return active;
    }
}
