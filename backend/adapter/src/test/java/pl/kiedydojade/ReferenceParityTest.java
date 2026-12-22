package pl.kiedydojade;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import pl.kiedydojade.adapter.cityapi.bus.RecordingPositionSource;
import pl.kiedydojade.adapter.gtfs.GtfsTimetableSource;
import pl.kiedydojade.domain.bus.FilterSettings;
import pl.kiedydojade.domain.bus.Observation;
import pl.kiedydojade.domain.bus.Passage;
import pl.kiedydojade.domain.timetable.Timetable;
import pl.kiedydojade.domain.bus.TrackerSettings;
import pl.kiedydojade.domain.timetable.Trip;
import pl.kiedydojade.core.bus.tracking.Processor;
import pl.kiedydojade.core.bus.tracking.ReadingFilter;
import pl.kiedydojade.support.TestData;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import pl.kiedydojade.domain.enums.Language;

/**
 * The Java port must produce what the Python reference produced on the same recorded data: the same trips from
 * the GTFS files, and for every reading the same filter verdict, match, delay and passages.
 * The expected results are testdata/expected/*.jsonl, written by reference/python/tools/export_golden.py.
 */
class ReferenceParityTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
            .withZone(ZoneOffset.UTC);
    private static final LocalDate DAY = LocalDate.of(2026, 12, 6);

    @ParameterizedTest
    @ValueSource(strings = {"134_1236-1242", "134_1236-1251"})
    void sameResultsAsPythonReference(String replay) throws Exception {
        List<JsonNode> expected = new ArrayList<>();
        for (String line : Files.readAllLines(TestData.dir().resolve("expected/" + replay + ".jsonl"))) {
            expected.add(JSON.readTree(line));
        }
        List<JsonNode> actual = actual(replay);
        assertThat(actual).hasSameSizeAs(expected);
        for (int i = 0; i < expected.size(); i++) {
            String diff = diff("$", expected.get(i), actual.get(i));
            assertThat(diff).as("line %d of %s%n expected %s%n   actual %s", i + 1, replay, expected.get(i), actual.get(i))
                    .isNull();
        }
    }

    @Test
    void settingsDefaultsAreTheConfigValuesUsedForTheGoldenFiles() {
        assertThat(FilterSettings.defaults()).isEqualTo(new FilterSettings(300, 80, 3));
        assertThat(TrackerSettings.defaults()).isEqualTo(new TrackerSettings(150, 20, 40, 40, 50, 200, 20, 15, 60, 180, 180, 10, 3, 80, 180));   // the last five are new, the reference has none
    }

    // ------------------------------------------------------------ the rows, in the golden files' shape

    private List<JsonNode> actual(String replay) {
        Timetable tt = new GtfsTimetableSource(TestData.gtfs(), List.of("134")).forDay(DAY);
        List<Map<String, Object>> rows = new ArrayList<>();
        tt.trips().stream().sorted(Comparator.comparing(Trip::tripId)).forEach(t -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("kind", "timetable");
            m.put("trip_id", t.tripId());
            m.put("brigade", t.brigade());
            m.put("direction_id", t.directionId());
            m.put("headsign", t.headsign());
            m.put("variant", t.variant());
            m.put("shape_id", t.shapeId());
            m.put("start", ts(t.start()));
            m.put("end", ts(t.end()));
            m.put("stops", t.stops().size());
            m.put("last_along_m", t.stops().getLast().alongM());
            m.put("request_stops", t.stops().stream().filter(s -> s.requestStop()).count());
            rows.add(m);
        });
        var processor = new Processor(tt, TrackerSettings.defaults(), new ReadingFilter(FilterSettings.defaults()));
        var source = new RecordingPositionSource(TestData.replay(replay), Set.of("134"));
        while (source.hasNext()) {
            for (Observation o : processor.process(source.fetch())) {
                rows.add(observation(o));
            }
        }
        processor.trackers().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("kind", "passages");
            m.put("vehicle", e.getKey());
            m.put("trip_id", e.getValue().trip() != null ? e.getValue().trip().tripId() : null);
            m.put("passages", e.getValue().passages().stream().map(ReferenceParityTest::passage).toList());
            rows.add(m);
        });
        return rows.stream().map(JSON::valueToTree).map(n -> (JsonNode) n).toList();
    }

    private static Map<String, Object> observation(Observation o) {
        var r = o.reading();
        var st = o.status();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("kind", "obs");
        m.put("fetched_at", ts(o.fetchedAt()));
        m.put("vehicle", r.vehicle());
        m.put("line", r.line());
        m.put("brigade", r.brigade());
        m.put("gps_time", ts(r.time()));
        m.put("lat", r.lat());
        m.put("lon", r.lon());
        m.put("filter", o.filter().code());
        m.put("match", st != null ? st.status().code() : null);
        m.put("trip_id", o.ourTripId());
        m.put("reason", st != null ? st.reason().text(Language.DEFAULT) : null);
        m.put("along_m", st != null ? st.alongM() : null);
        m.put("dist_m", st != null ? st.distM() : null);
        m.put("delay_min", st != null ? st.delayMin() : null);
        m.put("delay_note", st != null ? st.delayNote().text(Language.DEFAULT) : null);
        m.put("last_passage", st != null && st.lastPassage() != null ? passage(st.lastPassage()) : null);
        m.put("rt_trip_id", o.rtTripId());
        m.put("rt_time", o.rt() != null ? ts(o.rt().time()) : null);
        return m;
    }

    private static Map<String, Object> passage(Passage p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("index", p.index());
        m.put("seq", p.stop().seq());
        m.put("stop_id", p.stop().stopId());
        m.put("actual", ts(p.actual()));
        m.put("scheduled", ts(p.scheduled()));
        m.put("method", p.method().label(Language.DEFAULT));
        m.put("delay_min", p.delayMin());
        return m;
    }

    private static String ts(Instant t) {
        return TS.format(t.truncatedTo(ChronoUnit.MILLIS));
    }

    // ------------------------------------------------------------ comparison

    /** null when equal: strings exactly, timestamps to 1 ms, numbers to 1e-6 (relative for large ones). */
    private static String diff(String path, JsonNode want, JsonNode got) {
        if (want.isObject() && got.isObject()) {
            Set<String> names = new java.util.TreeSet<>();
            want.propertyNames().forEach(names::add);
            got.propertyNames().forEach(names::add);
            for (String n : names) {
                String d = diff(path + "." + n, want.has(n) ? want.get(n) : null, got.has(n) ? got.get(n) : null);
                if (d != null) {
                    return d;
                }
            }
            return null;
        }
        if (want == null || got == null) {
            return path + ": " + want + " vs " + got;
        }
        if (want.isArray() && got.isArray()) {
            if (want.size() != got.size()) {
                return path + ": " + want.size() + " items vs " + got.size();
            }
            for (int i = 0; i < want.size(); i++) {
                String d = diff(path + "[" + i + "]", want.get(i), got.get(i));
                if (d != null) {
                    return d;
                }
            }
            return null;
        }
        if (want.isNumber() && got.isNumber()) {
            double a = want.doubleValue();
            double b = got.doubleValue();
            return Math.abs(a - b) <= 1e-6 * Math.max(1, Math.abs(a)) ? null : path + ": " + a + " vs " + b;
        }
        if (want.isString() && got.isString()) {
            String a = want.asString();
            String b = got.asString();
            if (a.equals(b)) {
                return null;
            }
            if (a.endsWith("Z") && b.endsWith("Z") && a.length() == 24 && b.length() == 24) {
                long ms = Math.abs(ChronoUnit.MILLIS.between(Instant.parse(a), Instant.parse(b)));
                return ms <= 1 ? null : path + ": " + a + " vs " + b;
            }
            return path + ": \"" + a + "\" vs \"" + b + "\"";
        }
        return want.equals(got) ? null : path + ": " + want + " vs " + got;
    }
}
