package pl.kiedydojade.adapter.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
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
import pl.kiedydojade.adapter.cityapi.RecordingPositionSource;
import pl.kiedydojade.adapter.gtfs.GtfsTimetableSource;
import pl.kiedydojade.config.KiedyProperties;
import pl.kiedydojade.domain.model.AgreementStats;
import pl.kiedydojade.domain.model.FilterSettings;
import pl.kiedydojade.domain.model.Observation;
import pl.kiedydojade.domain.model.TrackerSettings;
import pl.kiedydojade.domain.port.ObservationStore;
import pl.kiedydojade.domain.tracking.LiveTracking;
import pl.kiedydojade.support.TestData;

/** Endpoints and static files, on a LiveTracking that replayed the first polls of a recording. */
@WebMvcTest(WebController.class)
@EnableConfigurationProperties(KiedyProperties.class)
@Import(WebControllerTest.Beans.class)
class WebControllerTest {
    @TestConfiguration
    static class Beans {
        static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-06T11:42:30Z"), ZoneOffset.UTC);

        @Bean
        Clock clock() {
            return CLOCK;
        }

        @Bean
        ObservationStore store() {
            return new ObservationStore() {
                @Override
                public void save(List<Observation> observations) {}

                @Override
                public AgreementStats agreement(Instant since) {
                    return new AgreementStats(new AgreementStats.Counts(0, 0L, 0L, 0L, 0L, 0L, 0L, null, null),
                            List.of(), List.of(), List.of(), List.of());
                }
            };
        }

        @Bean
        LiveTracking tracking(Clock clock, ObservationStore store) {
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
    void liveSnapshotListsTheMatchedBusesInTheJsonTheFrontendReads() throws Exception {
        mvc.perform(get("/api/live")).andExpect(status().isOk())
                .andExpect(jsonPath("$.lines[0]").value("134"))
                .andExpect(jsonPath("$.vehicles.length()").value(4))
                .andExpect(jsonPath("$.vehicles[0].vehicle").exists())
                .andExpect(jsonPath("$.vehicles[0].age_s").exists())
                .andExpect(jsonPath("$.vehicles[?(@.vehicle=='1710')].last_stop_actual").isNotEmpty())
                .andExpect(jsonPath("$.vehicles[0].dist_from_route_m").exists())
                .andExpect(jsonPath("$.vehicles[0].rt_agrees").exists())
                .andExpect(jsonPath("$.unmatched").isEmpty())
                .andExpect(jsonPath("$.last_poll").exists());
    }

    @Test
    void oneMainRoutePerDirectionOf134() throws Exception {
        mvc.perform(get("/api/routes")).andExpect(status().isOk())
                .andExpect(jsonPath("$.routes.length()").value(2))
                .andExpect(jsonPath("$.routes[0].direction_id").value("0"))
                .andExpect(jsonPath("$.routes[0].headsign").value("Metro Marymont"))
                .andExpect(jsonPath("$.routes[0].stops.length()").value(31))
                .andExpect(jsonPath("$.routes[0].stops[0].name").value("Olesin 01"))
                .andExpect(jsonPath("$.routes[1].headsign").value("Olesin"))
                .andExpect(jsonPath("$.routes[1].stops.length()").value(34));
    }

    @Test
    void vehicleDetailHasRouteAndStopPositions() throws Exception {
        mvc.perform(get("/api/vehicle/1710")).andExpect(status().isOk())
                .andExpect(jsonPath("$.trip_id").value("2026-12-06:134:NdS:2:1225"))
                .andExpect(jsonPath("$.points[0].length()").value(2))
                .andExpect(jsonPath("$.stops[0].scheduled").exists())
                .andExpect(jsonPath("$.stops[0].request_stop").exists());
        mvc.perform(get("/api/vehicle/nobody")).andExpect(status().isNotFound());
    }

    @Test
    void basemapFallsBackToDimmedOsmWithoutAKey() throws Exception {
        mvc.perform(get("/api/map")).andExpect(status().isOk())
                .andExpect(jsonPath("$.dimmed").value(true))
                .andExpect(jsonPath("$.url").value("https://tile.openstreetmap.org/{z}/{x}/{y}.png"));
    }

    @Test
    void agreementAndPagesAndStaticFiles() throws Exception {
        mvc.perform(get("/api/agreement")).andExpect(status().isOk()).andExpect(jsonPath("$.counts.total").value(0))
                .andExpect(jsonPath("$.by_status").isEmpty());
        mvc.perform(get("/api/agreement").param("since", "2026-12-06T11:00:00+00:00")).andExpect(status().isOk());
        for (String path : List.of("/", "/agreement", "/static/logo.png", "/static/favicon.png")) {
            mvc.perform(get(path)).andExpect(status().isOk());
        }
    }

}
