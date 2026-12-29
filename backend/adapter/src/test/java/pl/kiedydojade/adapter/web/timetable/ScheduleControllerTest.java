package pl.kiedydojade.adapter.web.timetable;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import pl.kiedydojade.core.config.KiedyProperties;
import pl.kiedydojade.core.timetable.service.ScheduleService;
import pl.kiedydojade.domain.bus.FleetBus;
import pl.kiedydojade.domain.forecast.Forecast;
import pl.kiedydojade.domain.timetable.ScheduleView;
import pl.kiedydojade.domain.timetable.TripSchedule;
import pl.kiedydojade.core.bus.port.FleetHistory;
import pl.kiedydojade.core.forecast.port.Forecaster;
import pl.kiedydojade.core.timetable.port.TimetableView;

/** The timetable page's endpoints on a stubbed timetable: three trips, one of them measured. */
@WebMvcTest(ScheduleController.class)
@EnableConfigurationProperties(KiedyProperties.class)
@Import({ScheduleControllerTest.Beans.class, ScheduleService.class})
class ScheduleControllerTest {
    /** 2026-12-06 is a Sunday; Warsaw is UTC+1 in December. */
    static final Instant T0900 = Instant.parse("2026-12-06T08:00:00Z");

    @TestConfiguration
    static class Beans {
        @Bean
        Clock clock() {
            return Clock.fixed(Instant.parse("2026-12-06T08:30:00Z"), ZoneOffset.UTC);   // 09:30 local
        }

        @Bean
        TimetableView view() {
            return new TimetableView() {
                @Override
                public List<ScheduleView.Direction> directions(String line, LocalDate day) {
                    return List.of(new ScheduleView.Direction("0", "Olesin",
                            List.of(new ScheduleView.Stop("s1", "Żerań FSO 03"), new ScheduleView.Stop("s2", "Metro"))));
                }

                @Override
                public List<ScheduleView.Arrival> arrivals(String line, String dir, String stop, LocalDate day) {
                    return List.of(
                            new ScheduleView.Arrival("a:b:c:t1", "004", "Olesin", "0", 2, T0900, T0900.plusSeconds(150), 2.5,
                                    "dwell", "1001", null,
                                    new ScheduleView.Start("Metro", 1.0, false)),
                            new ScheduleView.Arrival("a:b:c:t2", "005", "Olesin", "0", 2, T0900.plusSeconds(3600), null, null,
                                    null, null, null, null),
                            new ScheduleView.Arrival("a:b:c:t3", "006", "Olesin", "0", 2, T0900.plusSeconds(3600 * 20), null,
                                    null, null, null, null, null));
                }
            };
        }

        @Bean
        FleetHistory history() {
            return new FleetHistory() {
                @Override
                public List<LinePassage> lineDay(String line, java.time.LocalDate day) {
                    return List.of();
                }

                @Override
                public List<pl.kiedydojade.domain.bus.VehiclePassage> vehicleDay(String vehicle, java.time.LocalDate day) {
                    return List.of();
                }

                @Override
                public List<DayRun> vehiclesOn(java.time.LocalDate day) {
                    return List.of();
                }

                @Override
                public List<FleetBus> recordedAt(Instant at) {
                    return List.of();
                }

                @Override
                public List<FleetBus> scheduledAt(Instant at) {
                    return List.of();
                }

                @Override
                public Optional<TripSchedule> tripAt(String tripId, Instant at) {
                    var stop = new TripSchedule.Stop(2, "s2", "Metro", false, 52.3, 21.0, at.plusSeconds(3600), null, null, null);
                    return Optional.of(new TripSchedule(tripId, "134", "Olesin", "0", "005", List.of(stop)));
                }
            };
        }

        @Bean
        Forecaster forecaster() {
            return new Forecaster() {
                @Override
                public String version() {
                    return "test";
                }

                @Override
                public Optional<Forecast> forecast(TripSchedule trip, int stopSeq, Instant asOf) {
                    var s = trip.stops().getFirst().scheduled();
                    return Optional.of(new Forecast(s.plusSeconds(120), s.plusSeconds(60), s.plusSeconds(300), "test"));
                }
            };
        }
    }

    @Autowired
    MockMvc mvc;

    @Test
    void optionsListDirectionsWithTheirStops() throws Exception {
        mvc.perform(get("/api/schedule/options?date=2026-12-06")).andExpect(status().isOk())
                .andExpect(jsonPath("$.line").value("134")).andExpect(jsonPath("$.date").value("2026-12-06"))
                .andExpect(jsonPath("$.directions[0].headsign").value("Olesin"))
                .andExpect(jsonPath("$.directions[0].stops[1].stop_id").value("s2"));
    }

    @Test
    void boardMarksTheNextTripAndSummarisesWhatWasMeasured() throws Exception {
        mvc.perform(get("/api/schedule?direction=0&stop=s2&at=2026-12-06T09:30")).andExpect(status().isOk())
                .andExpect(jsonPath("$.weekday").value("niedziela")).andExpect(jsonPath("$.stop_name").value("Metro"))
                .andExpect(jsonPath("$.rows.length()").value(3)).andExpect(jsonPath("$.rows[0].scheduled").value("09:00"))
                .andExpect(jsonPath("$.rows[0].actual").value("09:02:30"))
                .andExpect(jsonPath("$.rows[0].method").value("postój"))
                .andExpect(jsonPath("$.rows[0].forecast").doesNotExist())          // none was stored
                .andExpect(jsonPath("$.rows[0].en_route_min").value(1.5))           // 2.5 here, 1.0 at Metro
                .andExpect(jsonPath("$.rows[0].en_route_from").value("Metro"))
                .andExpect(jsonPath("$.next_index").value(1))                       // 10:00 is the first at/after 09:30
                .andExpect(jsonPath("$.rows[1].forecast.at").exists())              // within 3 h ahead
                .andExpect(jsonPath("$.rows[2].forecast").doesNotExist())           // too far ahead
                .andExpect(jsonPath("$.summary.trips").value(3)).andExpect(jsonPath("$.summary.measured").value(1))
                .andExpect(jsonPath("$.summary.mean_delay_min").value(2.5));
    }

    @Test
    void forecastsForAnotherDayOnlyOnTheDevAddress() throws Exception {
        String query = "?direction=0&stop=s2&at=2026-12-04T09:30";
        mvc.perform(get("/api/schedule" + query)).andExpect(status().isOk())
                .andExpect(jsonPath("$.rows[1].forecast").doesNotExist());
        mvc.perform(get("/api/dev/schedule" + query)).andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.length()").value(3));
    }

    @Test
    void anUnknownLineIsRejected() throws Exception {
        mvc.perform(get("/api/schedule?line=999&direction=0&stop=s2")).andExpect(status().is4xxClientError());
    }

    @Test
    void thePageIsServed() throws Exception {
        mvc.perform(get("/rozklad")).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("<title>Rozkład jazdy")));
    }
}
