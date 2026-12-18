package pl.kiedydojade.adapter.web.heatmap;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import pl.kiedydojade.adapter.cityapi.bus.RecordingPositionSource;
import pl.kiedydojade.adapter.gtfs.GtfsTimetableSource;
import pl.kiedydojade.core.bus.port.ObservationStore;
import pl.kiedydojade.core.bus.tracking.LiveTracking;
import pl.kiedydojade.core.config.KiedyProperties;
import pl.kiedydojade.core.heatmap.port.SegmentHeatStore;
import pl.kiedydojade.core.heatmap.service.HeatmapService;
import pl.kiedydojade.domain.bus.AgreementStats;
import pl.kiedydojade.domain.bus.FilterSettings;
import pl.kiedydojade.domain.bus.Observation;
import pl.kiedydojade.domain.bus.TrackerSettings;
import pl.kiedydojade.domain.heatmap.HeatFilter;
import pl.kiedydojade.domain.heatmap.SegmentHeat;
import pl.kiedydojade.support.TestData;

/** The heatmap's endpoints on the line 134 test timetable and a stubbed store that remembers what it was asked. */
@WebMvcTest(HeatmapController.class)
@EnableConfigurationProperties(KiedyProperties.class)
@Import({HeatmapControllerTest.Beans.class, HeatmapService.class})
class HeatmapControllerTest {
    /** 2026-12-07 12:00 in Warsaw. */
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-07T11:00:00Z"), ZoneOffset.UTC);
    static final List<HeatFilter> ASKED = new ArrayList<>();

    @TestConfiguration
    static class Beans {
        @Bean
        Clock clock() {
            return CLOCK;
        }

        @Bean
        SegmentHeatStore store() {
            return f -> {
                ASKED.add(f);
                return List.of(new SegmentHeat("a", "b", 3, 180.04, 150, 210, null, 150, 12));
            };
        }

        @Bean
        LiveTracking tracking() {
            ObservationStore store = new ObservationStore() {
                @Override
                public void save(List<Observation> observations) {}

                @Override
                public AgreementStats agreement(Instant since) {
                    return new AgreementStats(new AgreementStats.Counts(0, 0L, 0L, 0L, 0L, 0L, 0L, null, null),
                            List.of(), List.of(), List.of(), List.of());
                }
            };
            var t = new LiveTracking(new GtfsTimetableSource(TestData.gtfs(), List.of("134")),
                    new RecordingPositionSource(TestData.replay("134_1236-1242"), java.util.Set.of("134")), store,
                    Clock.fixed(Instant.parse("2026-12-06T11:36:00Z"), ZoneOffset.UTC), List.of(),
                    FilterSettings.defaults(), TrackerSettings.defaults());
            t.pollOnce();
            return t;
        }
    }

    @Autowired
    MockMvc mvc;

    @BeforeEach
    void forget() {
        ASKED.clear();
    }

    @Test
    void segmentsAreDrawnFromTheTimetable() throws Exception {
        mvc.perform(get("/api/segments")).andExpect(status().isOk())
                .andExpect(jsonPath("$.lines[0]").value("134"))
                .andExpect(jsonPath("$.lines").value(org.hamcrest.Matchers.hasItem("326")))
                .andExpect(jsonPath("$.segments.length()").value(org.hamcrest.Matchers.greaterThan(10)))
                .andExpect(jsonPath("$.segments[0].from").exists())
                .andExpect(jsonPath("$.segments[0].to_name").exists())
                .andExpect(jsonPath("$.segments[0].lines[0]").value("134"))
                .andExpect(jsonPath("$.segments[0].points[0].length()").value(2));
    }

    @Test
    void byDefaultTheLast28WeekdayMorningsOfAllLines() throws Exception {
        mvc.perform(get("/api/segments/heat")).andExpect(status().isOk())
                .andExpect(jsonPath("$.from").value("2026-11-10"))
                .andExpect(jsonPath("$.to").value("2026-12-07"))
                .andExpect(jsonPath("$.days").value("weekday"))
                .andExpect(jsonPath("$.slot_from").value(14))
                .andExpect(jsonPath("$.min_n").value(5))
                .andExpect(jsonPath("$.segments[0].median_s").value(180.0))
                .andExpect(jsonPath("$.segments[0].typical_n").value(12))
                .andExpect(jsonPath("$.segments[0].scheduled_s").doesNotExist());
        var f = ASKED.getLast();
        org.junit.jupiter.api.Assertions.assertEquals(
                new HeatFilter(LocalDate.of(2026, 11, 10), LocalDate.of(2026, 12, 8), "weekday", 14, 18, null), f);
    }

    @Test
    void theFilterIsPassedOn() throws Exception {
        mvc.perform(get("/api/segments/heat").param("from", "2026-12-01").param("to", "2026-12-06")
                .param("days", "all").param("slot_from", "32").param("slot_to", "38").param("line", "326"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days").value("all"))
                .andExpect(jsonPath("$.line").value("326"));
        org.junit.jupiter.api.Assertions.assertEquals(
                new HeatFilter(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7), null, 32, 38, "326"), ASKED.getLast());
    }

    @Test
    void theSameFilterIsAnsweredFromMemory() throws Exception {
        mvc.perform(get("/api/segments/heat").param("days", "saturday")).andExpect(status().isOk());
        mvc.perform(get("/api/segments/heat").param("days", "saturday")).andExpect(status().isOk())
                .andExpect(jsonPath("$.segments[0].median_s").value(180.0));
        org.junit.jupiter.api.Assertions.assertEquals(1, ASKED.size());
    }

    @Test
    void aBadFilterIsRefused() throws Exception {
        mvc.perform(get("/api/segments/heat").param("days", "monday")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/segments/heat").param("slot_from", "18").param("slot_to", "18")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/segments/heat").param("line", "999")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/segments/heat").param("from", "2026-12-06").param("to", "2026-12-01")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/segments/heat").param("from", "2026-01-01").param("to", "2026-12-01")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/segments/heat").param("from", "yesterday")).andExpect(status().isBadRequest());
    }
}
