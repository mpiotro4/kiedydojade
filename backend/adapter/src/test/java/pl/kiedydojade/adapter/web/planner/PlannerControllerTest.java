package pl.kiedydojade.adapter.web.planner;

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
import pl.kiedydojade.core.forecast.forecaster.NaiveForecaster;
import pl.kiedydojade.domain.bus.FleetBus;
import pl.kiedydojade.domain.forecast.Forecast;
import pl.kiedydojade.domain.timetable.Ride;
import pl.kiedydojade.domain.timetable.ScheduleView;
import pl.kiedydojade.domain.timetable.TripSchedule;
import pl.kiedydojade.core.bus.port.FleetHistory;
import pl.kiedydojade.core.forecast.port.Forecaster;
import pl.kiedydojade.core.planner.port.RideSearch;
import pl.kiedydojade.core.planner.service.PlannerService;
import pl.kiedydojade.core.timetable.port.TimetableView;

/**
 * The trip planner on a stubbed timetable, at 09:30 local: three buses from Żerań FSO to Metro Bródno. The 09:20 one
 * already left, the 09:28 one is 4 min late (measured at its first stop), the 09:45 one has not started. The app's
 * forecaster is a stub that, like the segment model, also forecasts trips that have not started.
 */
@WebMvcTest(PlannerController.class)
@EnableConfigurationProperties(KiedyProperties.class)
@Import({PlannerControllerTest.Beans.class, PlannerService.class})
class PlannerControllerTest {
    /** 09:00 local on a Sunday (Warsaw is UTC+1 in December). */
    static final Instant T0900 = Instant.parse("2026-12-06T08:00:00Z");
    static final Instant NOW = T0900.plusSeconds(30 * 60);

    static Instant at(int min) {
        return T0900.plusSeconds(min * 60L);
    }

    @TestConfiguration
    static class Beans {
        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }

        @Bean
        TimetableView view() {
            return new TimetableView() {
                @Override
                public List<ScheduleView.Direction> directions(String line, LocalDate day) {
                    return List.of(
                            new ScheduleView.Direction("0", "Olesin", List.of(new ScheduleView.Stop("a1", "Annopol 01"),
                                    new ScheduleView.Stop("z1", "Żerań FSO 03"), new ScheduleView.Stop("m1", "Metro Bródno 03"))),
                            new ScheduleView.Direction("1", "Annopol", List.of(new ScheduleView.Stop("m2", "Metro Bródno 04"),
                                    new ScheduleView.Stop("z2", "Żerań FSO 04"), new ScheduleView.Stop("a2", "Annopol 02"))));
                }

                @Override
                public List<ScheduleView.Arrival> arrivals(String line, String dir, String stop, LocalDate day) {
                    return List.of();
                }
            };
        }

        @Bean
        RideSearch search() {
            return (line, from, to, day, after, limit) -> List.of(
                    new Ride("t20", line, "001", "Olesin", "0", 2, "Żerań FSO 03", at(20), 3, "Metro Bródno 03", at(30)),
                    new Ride("t28", line, "002", "Olesin", "0", 2, "Żerań FSO 03", at(28), 3, "Metro Bródno 03", at(38)),
                    new Ride("t45", line, "003", "Olesin", "0", 2, "Żerań FSO 03", at(45), 3, "Metro Bródno 03", at(55)));
        }

        @Bean
        FleetHistory history() {
            return new FleetHistory() {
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
                    return List.of(new FleetBus("134", "002", "1710", 52.29, 21.0, at.minusSeconds(20), "t28", "Olesin",
                            "0", "confirmed", 4.0, "Annopol 01", at(23), at(27)));
                }

                @Override
                public List<FleetBus> scheduledAt(Instant at) {
                    return List.of();
                }

                @Override
                public Optional<TripSchedule> tripAt(String tripId, Instant at) {
                    int start = switch (tripId) {
                        case "t20" -> 15;
                        case "t28" -> 23;
                        default -> 40;
                    };
                    Instant s1 = at(start), s2 = at(start + 5), s3 = at(start + 15);
                    var stops = switch (tripId) {
                        case "t20" -> List.of(stop(1, "Annopol 01", s1, s1), stop(2, "Żerań FSO 03", s2, s2),
                                stop(3, "Metro Bródno 03", s3, null));
                        case "t28" -> List.of(stop(1, "Annopol 01", s1, s1.plusSeconds(240)),
                                stop(2, "Żerań FSO 03", s2, null), stop(3, "Metro Bródno 03", s3, null));
                        default -> List.of(stop(1, "Annopol 01", s1, null), stop(2, "Żerań FSO 03", s2, null),
                                stop(3, "Metro Bródno 03", s3, null));
                    };
                    return Optional.of(new TripSchedule(tripId, "134", "Olesin", "0", "00x", stops,
                            List.of(new double[] {52.28, 21.0}, new double[] {52.29, 21.0}, new double[] {52.295, 21.01},
                                    new double[] {52.30, 21.03})));
                }
            };
        }

        static TripSchedule.Stop stop(int seq, String name, Instant scheduled, Instant actual) {
            return new TripSchedule.Stop(seq, "s" + seq, name, false, 52.28 + seq * 0.01, 21.0 + seq * 0.01, scheduled, actual,
                    actual == null ? null : "dwell",
                    actual == null ? null : java.time.Duration.between(scheduled, actual).getSeconds() / 60.0);
        }

        /** Keep-delay where it has a forecast, otherwise the timetable + 1 min, ±0.5 min; always has an answer. */
        @Bean
        Forecaster forecaster() {
            var naive = new NaiveForecaster();
            return new Forecaster() {
                @Override
                public String version() {
                    return "stub-v1";
                }

                @Override
                public Optional<Forecast> forecast(TripSchedule trip, int stopSeq, Instant asOf) {
                    return naive.forecast(trip, stopSeq, asOf).map(f -> new Forecast(f.at(), f.p10(), f.p90(), version()))
                            .or(() -> trip.stops().stream().filter(s -> s.seq() == stopSeq).findFirst().map(s -> {
                                Instant at = s.scheduled().plusSeconds(60);
                                return new Forecast(at, at.minusSeconds(30), at.plusSeconds(30), version());
                            }));
                }
            };
        }
    }

    @Autowired
    MockMvc mvc;

    @Test
    void stopsListWhereEachStopLeadsWithoutPoleCodes() throws Exception {
        mvc.perform(get("/api/plan/stops?date=2026-12-06")).andExpect(status().isOk())
                .andExpect(jsonPath("$.line").value("134"))
                .andExpect(jsonPath("$.stops.length()").value(3))
                .andExpect(jsonPath("$.stops[0].name").value("Annopol"))
                .andExpect(jsonPath("$.stops[0].reachable[0]").value("Metro Bródno"))
                .andExpect(jsonPath("$.stops[0].reachable[1]").value("Żerań FSO"))
                .andExpect(jsonPath("$.stops[2].name").value("Żerań FSO"))          // Polish order: Ż after M
                .andExpect(jsonPath("$.stops[2].reachable.length()").value(2));
    }

    @Test
    void planSkipsTheBusThatLeftAndCarriesTheLiveDelay() throws Exception {
        mvc.perform(get("/api/plan").param("from", "Żerań FSO").param("to", "Metro Bródno")).andExpect(status().isOk())
                .andExpect(jsonPath("$.live").value(true))
                .andExpect(jsonPath("$.rides.length()").value(2))
                .andExpect(jsonPath("$.rides[0].trip_id").value("t28"))
                .andExpect(jsonPath("$.rides[0].from_stop").value("Żerań FSO"))
                .andExpect(jsonPath("$.rides[0].departure_scheduled").value("09:28"))
                .andExpect(jsonPath("$.rides[0].departure_expected").value("09:32"))
                .andExpect(jsonPath("$.rides[0].arrival_expected").value("09:42"))
                .andExpect(jsonPath("$.rides[0].arrival_delay_min").value(4.0))
                .andExpect(jsonPath("$.rides[0].source").value("live"))
                .andExpect(jsonPath("$.rides[0].estimates.length()").value(2))
                .andExpect(jsonPath("$.rides[0].estimates[0].model").value("naive-keep-delay-v1"))
                .andExpect(jsonPath("$.rides[0].estimates[0].delay_min").value(4.0))
                // 12 min ahead: keep-delay's backtest MAE 1.97 min, times 1.6
                .andExpect(jsonPath("$.rides[0].estimates[0].plus_minus_min").value(3.2))
                .andExpect(jsonPath("$.rides[0].estimates[1].model").value("stub-v1"))
                .andExpect(jsonPath("$.rides[0].last_seen.stop").value("Annopol"))
                .andExpect(jsonPath("$.rides[0].bus.age_s").value(20))
                .andExpect(jsonPath("$.rides[0].stops.length()").value(2))
                .andExpect(jsonPath("$.rides[0].path[0].length()").value(2))
                .andExpect(jsonPath("$.rides[1].trip_id").value("t45"))
                // a forecast, but no tracker data: not live
                .andExpect(jsonPath("$.rides[1].source").value("forecast"))
                .andExpect(jsonPath("$.rides[1].arrival_delay_min").value(1.0))
                .andExpect(jsonPath("$.rides[1].estimates.length()").value(1))
                .andExpect(jsonPath("$.rides[1].estimates[0].model").value("stub-v1"))
                .andExpect(jsonPath("$.rides[1].estimates[0].delay_min").value(1.0))
                .andExpect(jsonPath("$.rides[1].estimates[0].plus_minus_min").value(0.5))
                .andExpect(jsonPath("$.rides[1].last_seen").doesNotExist())
                .andExpect(jsonPath("$.rides[1].bus").doesNotExist());
    }

    @Test
    void theSameStopTwiceIsRejected() throws Exception {
        mvc.perform(get("/api/plan").param("from", "Annopol").param("to", "Annopol"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void thePageIsServedAsTheMainPage() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("planer podróży</title>")));
    }

    @Test
    void brigadeChartHasTheRunWithItsCurrentDelayAndAForecastAtB() throws Exception {
        mvc.perform(get("/api/plan/brigade").param("from", "Żerań FSO").param("to", "Metro Bródno")
                        .param("brigade", "002").param("trip_id", "t28")).andExpect(status().isOk())
                .andExpect(jsonPath("$.brigade").value("002"))
                .andExpect(jsonPath("$.chosen").value("t28"))
                .andExpect(jsonPath("$.runs.length()").value(1))
                .andExpect(jsonPath("$.runs[0].status").value("running"))
                .andExpect(jsonPath("$.runs[0].departure_scheduled").value("09:28"))
                .andExpect(jsonPath("$.runs[0].arrival_scheduled").value("09:38"))
                .andExpect(jsonPath("$.runs[0].current_delay_min").value(4.0))
                .andExpect(jsonPath("$.runs[0].forecast_min").value(4.0))
                .andExpect(jsonPath("$.runs[0].typical").doesNotExist());
    }

    @Test
    void brigadeNeedsTwoDifferentStops() throws Exception {
        mvc.perform(get("/api/plan/brigade").param("from", "A").param("to", "A").param("brigade", "1"))
                .andExpect(status().isBadRequest());
    }
}
