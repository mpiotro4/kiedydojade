package pl.kiedydojade.adapter.gtfs;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.IntStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import pl.kiedydojade.core.planner.network.NetworkBuilder;
import pl.kiedydojade.core.planner.network.TransitNetwork;
import pl.kiedydojade.core.planner.port.NetworkSource;
import pl.kiedydojade.domain.enums.GtfsFile;
import pl.kiedydojade.domain.enums.TransportMode;

/**
 * Reads the trip planner's timetable from the GTFS files: all bus, tram and metro lines of several days in one pass.
 * Only one trip's stop times are held at a time, so the pass needs little memory. The metro comes as a few model trips
 * with how often they run ({@code frequencies.txt}); each is repeated at that interval.
 */
public final class GtfsNetworkSource implements NetworkSource {
    private static final Logger log = LoggerFactory.getLogger(GtfsNetworkSource.class);
    /** GTFS pickup_type and drop_off_type: no passengers; by request. */
    private static final String NONE = "1";
    private static final String ON_REQUEST = "3";

    private final Path dir;

    public GtfsNetworkSource(Path dir) {
        this.dir = dir;
    }

    private record TripRow(String line, TransportMode mode, String directionId, String headsign, String shapeId,
                           Set<LocalDate> days) {}

    private record Frequency(long from, long to, int headwayS) {}

    private record Call(int seq, String stopId, int arr, int dep, boolean boards, boolean onRequest) {}

    @Override
    public TransitNetwork load(LocalDate first, int days) {
        long t0 = System.nanoTime();
        LocalDate last = first.plusDays(days - 1L);
        NetworkBuilder out = new NetworkBuilder(GtfsTimetableSource.serviceDayOrigin(first), first, last);

        Map<String, TransportMode> modes = new HashMap<>();
        Csv.read(file(GtfsFile.ROUTES), r -> TransportMode.ofRouteType(r.get("route_type"))
                .ifPresent(m -> modes.put(r.get("route_id"), m)));
        Map<String, Set<LocalDate>> services = services(first, last);
        Map<String, TripRow> trips = new HashMap<>();
        Set<String> shapeIds = new HashSet<>();
        Map<String, String> shared = new HashMap<>();              // the same headsign and shape on thousands of trips
        Csv.read(file(GtfsFile.TRIPS), r -> {
            TransportMode mode = modes.get(r.get("route_id"));
            Set<LocalDate> on = services.get(r.get("service_id"));
            if (mode != null && on != null) {
                String shape = shared.computeIfAbsent(r.get("shape_id"), s -> s);
                trips.put(r.get("trip_id"), new TripRow(shared.computeIfAbsent(r.get("route_id"), s -> s), mode,
                        shared.computeIfAbsent(r.get("direction_id"), s -> s),
                        shared.computeIfAbsent(r.get("trip_headsign"), s -> s), shape, on));
                shapeIds.add(shape);
            }
        });
        Csv.read(file(GtfsFile.STOPS), r -> out.addStop(r.get("stop_id"), r.get("stop_name").strip(), r.get("stop_code"),
                r.get("town_name"), Double.parseDouble(r.get("stop_lat")), Double.parseDouble(r.get("stop_lon"))));
        Map<String, List<Frequency>> frequencies = frequencies();
        readShapes(shapeIds, out);

        var reader = new Object() {                                 // the trip being read: its rows come together
            String tripId;
            List<Call> calls = new ArrayList<>();
            final Set<String> done = new HashSet<>();

            void row(Csv.Row r) {
                String id = r.get("trip_id");
                if (!id.equals(tripId)) {
                    finish();
                    if (!done.add(id)) {
                        throw new IllegalStateException("stop_times.txt is not grouped by trip: " + id);
                    }
                    tripId = id;
                }
                String pickup = r.get("pickup_type");
                String dropOff = r.get("drop_off_type");
                calls.add(new Call(Integer.parseInt(r.get("stop_sequence")), r.get("stop_id"),
                        (int) GtfsTimetableSource.gtfsSeconds(r.get("arrival_time")),
                        (int) GtfsTimetableSource.gtfsSeconds(r.get("departure_time")),
                        !(pickup.equals(NONE) && dropOff.equals(NONE)), pickup.equals(ON_REQUEST)));
            }

            void finish() {
                if (tripId != null && calls.size() > 1) {
                    calls.sort(Comparator.comparingInt(Call::seq));
                    add(out, tripId, trips.get(tripId), calls, frequencies.getOrDefault(tripId, List.of()));
                }
                calls = new ArrayList<>();
            }
        };
        Csv.read(file(GtfsFile.STOP_TIMES), trips::containsKey, reader::row);
        reader.finish();
        TransitNetwork network = out.build();
        log.info("Trip planner timetable {} to {}: {} trips, {} patterns, {} places, read in {} ms", first, last,
                network.tripCount(), network.patterns().size(), network.places().size(), (System.nanoTime() - t0) / 1_000_000);
        return network;
    }

    private static void add(NetworkBuilder out, String tripId, TripRow trip, List<Call> calls, List<Frequency> frequencies) {
        int start = calls.getFirst().dep();
        var packed = new NetworkBuilder.Calls(calls.stream().map(Call::stopId).toArray(String[]::new),
                calls.stream().mapToInt(Call::seq).toArray(), calls.stream().mapToInt(c -> c.arr() - start).toArray(),
                calls.stream().mapToInt(c -> c.dep() - start).toArray(), flags(calls, true), flags(calls, false));
        for (LocalDate day : trip.days()) {
            Instant origin = GtfsTimetableSource.serviceDayOrigin(day);
            if (frequencies.isEmpty()) {
                out.addTrip(tripId, day, trip.line(), trip.mode(), trip.directionId(), trip.headsign(), trip.shapeId(), 0,
                        packed, origin.plusSeconds(start));
            }
            for (Frequency f : frequencies) {
                for (long t = f.from(); t < f.to(); t += f.headwayS()) {
                    out.addTrip(tripId, day, trip.line(), trip.mode(), trip.directionId(), trip.headsign(), trip.shapeId(),
                            f.headwayS(), packed, origin.plusSeconds(t));
                }
            }
        }
    }

    private static boolean[] flags(List<Call> calls, boolean boards) {
        boolean[] out = new boolean[calls.size()];
        IntStream.range(0, out.length).forEach(i -> out[i] = boards ? calls.get(i).boards() : calls.get(i).onRequest());
        return out;
    }

    private Map<String, List<Frequency>> frequencies() {
        Map<String, List<Frequency>> out = new HashMap<>();
        if (Files.exists(file(GtfsFile.FREQUENCIES))) {
            Csv.read(file(GtfsFile.FREQUENCIES), r -> {
                int headway = Integer.parseInt(r.get("headway_secs"));
                if (headway > 0) {
                    out.computeIfAbsent(r.get("trip_id"), k -> new ArrayList<>()).add(new Frequency(
                            GtfsTimetableSource.gtfsSeconds(r.get("start_time")),
                            GtfsTimetableSource.gtfsSeconds(r.get("end_time")), headway));
                }
            });
        }
        return out;
    }

    /** Which of the days each service runs on. */
    private Map<String, Set<LocalDate>> services(LocalDate first, LocalDate last) {
        Map<String, Set<LocalDate>> out = new HashMap<>();
        for (LocalDate day = first; !day.isAfter(last); day = day.plusDays(1)) {
            for (String service : GtfsTimetableSource.activeServices(dir, day)) {
                out.computeIfAbsent(service, k -> new TreeSet<>()).add(day);
            }
        }
        return out;
    }

    private void readShapes(Set<String> wanted, NetworkBuilder out) {
        record Points(float[] v, int[] n) {}
        Map<String, Points> read = new HashMap<>();
        Csv.read(file(GtfsFile.SHAPES), wanted::contains, r -> {
            int at = 2 * Integer.parseInt(r.get("shape_pt_sequence"));
            Points p = read.get(r.get("shape_id"));
            if (p == null || p.v().length < at + 2) {
                p = new Points(p == null ? new float[Math.max(256, at + 2)] : Arrays.copyOf(p.v(), 2 * at + 2),
                        p == null ? new int[1] : p.n());
                read.put(r.get("shape_id"), p);
            }
            p.v()[at] = Float.parseFloat(r.get("shape_pt_lat"));
            p.v()[at + 1] = Float.parseFloat(r.get("shape_pt_lon"));
            p.n()[0] = Math.max(p.n()[0], at + 2);
        });
        read.forEach((id, p) -> out.addShape(id, withoutGaps(p.v(), p.n()[0])));
    }

    /** The points in order; a number the feed skipped left zeros. */
    private static float[] withoutGaps(float[] v, int n) {
        float[] out = new float[n];
        int k = 0;
        for (int i = 0; i < n; i += 2) {
            if (v[i] != 0) {
                out[k++] = v[i];
                out[k++] = v[i + 1];
            }
        }
        return Arrays.copyOf(out, k);
    }

    private Path file(GtfsFile f) {
        return dir.resolve(f.fileName());
    }
}
