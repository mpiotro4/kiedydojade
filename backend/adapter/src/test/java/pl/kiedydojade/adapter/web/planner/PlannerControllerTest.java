package pl.kiedydojade.adapter.web.planner;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import pl.kiedydojade.core.bus.port.ObservationStore;
import pl.kiedydojade.core.bus.port.PositionSource;
import pl.kiedydojade.core.bus.tracking.LiveTracking;
import pl.kiedydojade.core.config.KiedyProperties;
import pl.kiedydojade.core.forecast.port.Forecaster;
import pl.kiedydojade.core.planner.network.NetworkBuilder;
import pl.kiedydojade.core.planner.port.NetworkSource;
import pl.kiedydojade.core.planner.port.RideHistory;
import pl.kiedydojade.core.planner.service.PlannerService;
import pl.kiedydojade.domain.bus.AgreementStats;
import pl.kiedydojade.domain.bus.FilterSettings;
import pl.kiedydojade.domain.bus.Observation;
import pl.kiedydojade.domain.bus.Poll;
import pl.kiedydojade.domain.bus.TrackerSettings;
import pl.kiedydojade.domain.enums.TransportMode;
import pl.kiedydojade.domain.forecast.Forecast;
import pl.kiedydojade.domain.time.Times;
import pl.kiedydojade.domain.timetable.Timetable;
import pl.kiedydojade.domain.timetable.TripSchedule;

/**
 * The trip planner at 09:00 on a made-up network: tram 9 from Annopol to Most at 09:05 and 09:25, 10 min on the way, then
 * bus 134 from Most to Zoo at 09:18 and 09:38. The forecaster says every tram takes 5 min longer than the timetable, so
 * the first change, which the timetable promises, does not work.
 */
@WebMvcTest(PlannerController.class)
@EnableConfigurationProperties(KiedyProperties.class)
@Import({PlannerControllerTest.Beans.class, PlannerService.class})
class PlannerControllerTest {
    private static final Instant NOW = Instant.parse("2026-12-07T08:00:00Z");
    private static final LocalDate DAY = LocalDate.of(2026, 12, 7);

    @TestConfiguration
    static class Beans {
        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }

        @Bean
        NetworkSource network() {
            return (first, days) -> {
                var b = new NetworkBuilder(NOW, first, first.plusDays(days - 1L));
                b.addStop("100101", "Annopol", "01", "Warszawa", 52.30, 21.00);
                b.addStop("200101", "Most", "01", "Warszawa", 52.25, 21.00);
                b.addStop("300101", "Zoo", "01", "Marki", 52.20, 21.00);
                for (int m : new int[] {0, 20}) {
                    b.addTrip("tram" + m, DAY, "9", TransportMode.TRAM, "0", "Most", "", 0, calls("100101", "200101", 10), at(5 + m));
                    b.addTrip("bus" + m, DAY, "134", TransportMode.BUS, "0", "Zoo", "", 0, calls("200101", "300101", 12), at(18 + m));
                }
                return b.build();
            };
        }

        private static Instant at(int minutes) {
            return NOW.plusSeconds(minutes * 60L);
        }

        private static NetworkBuilder.Calls calls(String from, String to, int minutes) {
            int[] times = {0, minutes * 60};
            return new NetworkBuilder.Calls(new String[] {from, to}, IntStream.range(0, 2).toArray(), times, times,
                    new boolean[] {true, true}, new boolean[2]);
        }

        @Bean
        LiveTracking tracking(Clock clock) {
            PositionSource none = () -> new Poll(List.of(), Map.of(), NOW);
            return new LiveTracking(day -> new Timetable(List.of(), Map.of()), none, new ObservationStore() {
                @Override
                public void save(List<Observation> observations) {}

                @Override
                public AgreementStats agreement(Instant since) {
                    throw new UnsupportedOperationException();
                }
            }, clock, List.of(), FilterSettings.defaults(), TrackerSettings.defaults());
        }

        @Bean
        Forecaster forecaster() {
            return new Forecaster() {
                @Override
                public String version() {
                    return "stub";
                }

                @Override
                public Optional<Forecast> forecast(TripSchedule trip, int stopSeq, Instant asOf) {
                    Instant at = trip.stops().get(stopSeq).scheduled().plusSeconds(trip.line().equals("9") && stopSeq == 1 ? 300 : 0);
                    return Optional.of(new Forecast(at, at.minusSeconds(60), at.plusSeconds(120), version()));
                }
            };
        }

        @Bean
        RideHistory history() {
            return (line, direction, stop, scheduled) -> scheduled.stream().filter(t -> Times.hm(t).equals("09:30"))
                    .limit(3).map(t -> 2.0).toList();
        }
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    PlannerService planner;
    @Autowired
    LiveTracking tracking;

    @BeforeEach
    void load() {
        tracking.pollOnce();
        planner.refreshTimetable();
    }

    @Test
    void stopsListThePlacesWithTheirLines() throws Exception {
        mvc.perform(get("/api/plan/stops")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "max-age=3600"))
                .andExpect(jsonPath("$.places.length()").value(3))
                .andExpect(jsonPath("$.places[1].id").value("2001"))
                .andExpect(jsonPath("$.places[1].name").value("Most"))
                .andExpect(jsonPath("$.places[1].town").doesNotExist())
                .andExpect(jsonPath("$.places[1].modes[0]").value("tram"))
                .andExpect(jsonPath("$.places[1].lines[1]").value("134"))
                .andExpect(jsonPath("$.places[2].town").value("Marki"));
    }

    @Test
    void theTimetableAndTheForecastAreSideBySide() throws Exception {
        mvc.perform(get("/api/plan?from=1001&to=3001")).andExpect(status().isOk())
                .andExpect(jsonPath("$.live").value(true))
                .andExpect(jsonPath("$.forecast").value(true))
                .andExpect(jsonPath("$.journeys.length()").value(1))
                // the tram is at Most at 09:20 instead of 09:15, so it misses the 09:18 bus and the next one is at 09:38
                .andExpect(jsonPath("$.journeys[0].departure").value("09:05"))
                .andExpect(jsonPath("$.journeys[0].arrival").value("09:50"))
                .andExpect(jsonPath("$.journeys[0].scheduled.departure").value("09:05"))
                .andExpect(jsonPath("$.journeys[0].scheduled.arrival").value("09:30"))
                .andExpect(jsonPath("$.journeys[0].scheduled.duration_min").value(25))
                .andExpect(jsonPath("$.journeys[0].later_min").value(20))
                .andExpect(jsonPath("$.journeys[0].arrival_p90").value("09:52"))
                .andExpect(jsonPath("$.journeys[0].changes").value(1))
                .andExpect(jsonPath("$.journeys[0].legs[0].from.code").value("01"))
                .andExpect(jsonPath("$.journeys[0].legs[0].stops[1].code").value("01"))
                .andExpect(jsonPath("$.journeys[0].legs[0].mode").value("tram"))
                .andExpect(jsonPath("$.journeys[0].legs[0].source").value("forecast"))
                .andExpect(jsonPath("$.journeys[0].legs[0].arrival_scheduled").value("09:15"))
                .andExpect(jsonPath("$.journeys[0].legs[0].arrival_expected").value("09:20"))
                .andExpect(jsonPath("$.journeys[0].legs[0].arrival_delay_min").value(5.0));
    }

    @Test
    void theOptionsNarrowTheConnections() throws Exception {
        mvc.perform(get("/api/plan?from=1001&to=3001&modes=tram,bus&changes=1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.journeys.length()").value(1));
        mvc.perform(get("/api/plan?from=1001&to=3001&modes=bus")).andExpect(jsonPath("$.journeys.length()").value(0));
        mvc.perform(get("/api/plan?from=1001&to=3001&changes=0")).andExpect(jsonPath("$.journeys.length()").value(0));
        for (String bad : List.of("modes=rower", "changes=4", "changes=-1", "margin=0", "margin=31", "margin=-71582787")) {
            mvc.perform(get("/api/plan?from=1001&to=3001&" + bad)).andExpect(status().isBadRequest());
        }
    }

    @Test
    void badQuestionsAreRefused() throws Exception {
        mvc.perform(get("/api/plan?from=1001&to=1001")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/plan?from=1001&to=9999")).andExpect(status().isNotFound());
        mvc.perform(get("/api/plan?from=1001&to=3001&at=2026-12-06T10:00")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/plan?from=1001&to=3001&at=2027-02-06T10:00")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/plan/usual?line=134&direction=0&stop=300101&scheduled=-1")).andExpect(status().isBadRequest());
    }

    @Test
    void usualLooksAtTheSameTimeOnTheDaysBefore() throws Exception {
        long due = NOW.plusSeconds(30 * 60).getEpochSecond();
        mvc.perform(get("/api/plan/usual?line=134&direction=0&stop=300101&scheduled=" + due)).andExpect(status().isOk())
                .andExpect(jsonPath("$.n").value(3)).andExpect(jsonPath("$.median").value(2.0));
    }

    @Test
    void thePageIsPublicAndInTheDevelopersView() throws Exception {
        for (String path : List.of("/planer", "/app")) {
            mvc.perform(get(path)).andExpect(status().isOk()).andExpect(content().string(containsString("<title>Planer podróży")));
        }
    }
}
