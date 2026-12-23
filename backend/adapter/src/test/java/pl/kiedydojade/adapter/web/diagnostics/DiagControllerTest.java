package pl.kiedydojade.adapter.web.diagnostics;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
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
import pl.kiedydojade.core.config.KiedyProperties;
import pl.kiedydojade.core.diagnostics.service.DiagService;
import pl.kiedydojade.domain.bus.AgreementStats;
import pl.kiedydojade.domain.bus.FilterSettings;
import pl.kiedydojade.domain.bus.Observation;
import pl.kiedydojade.domain.bus.TrackerSettings;
import pl.kiedydojade.core.diagnostics.port.LogBook;
import pl.kiedydojade.core.bus.port.ObservationStore;
import pl.kiedydojade.core.diagnostics.port.StoreStats;
import pl.kiedydojade.core.bus.tracking.LiveTracking;
import pl.kiedydojade.support.TestData;

/** The diagnostics endpoints on a LiveTracking that replayed the first polls of a recording. */
@WebMvcTest(DiagController.class)
@EnableConfigurationProperties(KiedyProperties.class)
@Import({DiagControllerTest.Beans.class, DiagService.class})
class DiagControllerTest {
    @TestConfiguration
    static class Beans {
        @Bean
        Clock clock() {
            return Clock.fixed(Instant.parse("2026-12-06T11:42:30Z"), ZoneOffset.UTC);
        }

        @Bean
        LogBook logs() {
            return (level, limit) -> List.of(new LogBook.Entry(Instant.parse("2026-12-06T11:40:00Z"), "WARN", "PollJob",
                    "something odd"));
        }

        @Bean
        StoreStats stats() {
            return today -> new StoreStats.Stats(Instant.parse("2026-12-06T11:42:00Z"), 240, 4, 17,
                    List.of(LocalDate.of(2026, 12, 6), LocalDate.of(2026, 12, 7)),
                    new StoreStats.Storage(500_000_000L, List.of(
                            new StoreStats.TableSize("positions", 2_000_000, 400_000_000L, 300_000_000L),
                            new StoreStats.TableSize("stop_passages", 5000, 1_000_000L, 800_000L)),
                            Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2026-12-06T00:00:00Z"),
                            List.of(new StoreStats.DayCount(LocalDate.of(2026, 12, 6), 17000))));
        }

        @Bean
        LiveTracking tracking(Clock clock) {
            ObservationStore store = new ObservationStore() {
                @Override
                public void save(List<Observation> observations) {}

                @Override
                public AgreementStats agreement(Instant since) {
                    return null;
                }
            };
            var t = new LiveTracking(new GtfsTimetableSource(TestData.gtfs(), List.of("134")),
                    new RecordingPositionSource(TestData.replay("134_1236-1242"), java.util.Set.of("134")), store,
                    Clock.fixed(Instant.parse("2026-12-06T11:36:00Z"), ZoneOffset.UTC), List.of(),
                    FilterSettings.defaults(), TrackerSettings.defaults());
            for (int i = 0; i < 24; i++) {
                t.pollOnce();
            }
            return t;
        }
    }

    @Autowired
    MockMvc mvc;

    @Test
    void reportsPollsVehiclesAndTheDatabase() throws Exception {
        mvc.perform(get("/api/diag")).andExpect(status().isOk())
                .andExpect(jsonPath("$.config.lines[0]").value("134"))
                .andExpect(jsonPath("$.poll.recent.length()").value(24))
                .andExpect(jsonPath("$.poll.recent[0].ok").value(true))
                .andExpect(jsonPath("$.poll.recent[0].fetched").isNumber())
                .andExpect(jsonPath("$.poll.consecutive_failures").value(0))
                .andExpect(jsonPath("$.vehicles.length()").value(4))
                .andExpect(jsonPath("$.vehicles[0].presence").exists())
                .andExpect(jsonPath("$.timetable.trips").isNumber())
                .andExpect(jsonPath("$.db.positions_last_hour").value(240))
                .andExpect(jsonPath("$.db.timetable_days.length()").value(2))
                .andExpect(jsonPath("$.db.storage.database_bytes").value(500000000))
                .andExpect(jsonPath("$.db.storage.tables[0].name").value("positions"))
                .andExpect(jsonPath("$.db.storage.span_days").value(5.0))
                .andExpect(jsonPath("$.db.storage.growth_bytes_per_day").value(80000000))
                .andExpect(jsonPath("$.db.storage.positions_per_day[0].positions").value(17000));
    }

    @Test
    void healthIsOneWordWhileReadingsArrive() throws Exception {
        mvc.perform(get("/health")).andExpect(status().isOk()).andExpect(content().string("ok"));
    }

    @Test
    void logsAreServedFromTheLogBook() throws Exception {
        mvc.perform(get("/api/diag/logs?level=WARN")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].message").value("something odd")).andExpect(jsonPath("$[0].level").value("WARN"));
    }

    @Test
    void thePageIsServed() throws Exception {
        mvc.perform(get("/diagnostyka")).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("diagnostyka</title>")));
    }
}
