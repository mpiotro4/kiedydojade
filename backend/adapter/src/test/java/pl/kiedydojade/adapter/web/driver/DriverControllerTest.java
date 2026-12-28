package pl.kiedydojade.adapter.web.driver;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import pl.kiedydojade.core.config.KiedyProperties;
import pl.kiedydojade.core.driver.port.DriverTimetable;
import pl.kiedydojade.core.driver.service.DriverService;
import pl.kiedydojade.domain.geo.Polyline;
import pl.kiedydojade.domain.timetable.StopTime;
import pl.kiedydojade.domain.timetable.Timetable;
import pl.kiedydojade.domain.timetable.Trip;

/** The driver app's endpoints on a stubbed timetable: brigade 004 of line 134 with two trips on one shape. */
@WebMvcTest(DriverController.class)
@EnableConfigurationProperties(KiedyProperties.class)
@Import({DriverControllerTest.Beans.class, DriverService.class})
class DriverControllerTest {
    static final Instant T0900 = Instant.parse("2026-12-06T08:00:00Z");

    @TestConfiguration
    static class Beans {
        @Bean
        Clock clock() {
            return Clock.fixed(Instant.parse("2026-12-05T23:30:00Z"), ZoneOffset.UTC);   // already the 6th in Warsaw
        }

        @Bean
        DriverTimetable timetable() {
            return new DriverTimetable() {
                @Override
                public List<Brigade> brigades(String line, LocalDate day) {
                    return List.of(new Brigade("004", T0900, T0900.plusSeconds(7200), 2));
                }

                @Override
                public Timetable day(String line, String brigade, LocalDate day) {
                    if (!brigade.equals("004")) {
                        return new Timetable(List.of(), Map.of());
                    }
                    return new Timetable(List.of(trip("late", day, T0900.plusSeconds(3600)), trip("early", day, T0900)),
                            Map.of("s", new Polyline(List.of(new double[] {52.0, 21.0}, new double[] {52.01, 21.0}),
                                    new double[] {0, 1112})));
                }
            };
        }

        static Trip trip(String id, LocalDate day, Instant start) {
            return new Trip(id, "134", day, "PcS", "004", "0", "Olesin", "v", "s", List.of(
                    new StopTime(0, "a", "A 01", 52.0, 21.0, start, start, 0, false),
                    new StopTime(1, "b", "B 01", 52.01, 21.0, start.plusSeconds(600), start.plusSeconds(600), 1112, true)));
        }
    }

    @Autowired
    MockMvc mvc;

    @Test
    void brigadesOfTheFirstLineTodayByDefault() throws Exception {
        mvc.perform(get("/api/driver/brigades")).andExpect(status().isOk())
                .andExpect(jsonPath("$.line").value("134")).andExpect(jsonPath("$.date").value("2026-12-06"))
                .andExpect(jsonPath("$.lines[0]").value("134"))
                .andExpect(jsonPath("$.brigades[0].brigade").value("004"))
                .andExpect(jsonPath("$.brigades[0].start").value(T0900.getEpochSecond()))
                .andExpect(jsonPath("$.brigades[0].trips").value(2));
    }

    @Test
    void theDayHasTheTripsInOrderAndEachShapeOnce() throws Exception {
        mvc.perform(get("/api/driver/day?line=134&brigade=004&date=2026-12-06")).andExpect(status().isOk())
                .andExpect(jsonPath("$.trips[0].trip_id").value("early")).andExpect(jsonPath("$.trips[1].trip_id").value("late"))
                .andExpect(jsonPath("$.trips[0].stops[1].departure").value(T0900.getEpochSecond() + 600))
                .andExpect(jsonPath("$.trips[0].stops[1].along_m").value(1112.0))
                .andExpect(jsonPath("$.trips[0].stops[1].request_stop").value(true))
                .andExpect(jsonPath("$.shapes.length()").value(1))
                .andExpect(jsonPath("$.shapes.s[1][0]").value(52.01)).andExpect(jsonPath("$.shapes.s[1][2]").value(1112.0));
    }

    @Test
    void anUnknownBrigadeIsNotFoundAndABadDateIsRejected() throws Exception {
        mvc.perform(get("/api/driver/day?line=134&brigade=999")).andExpect(status().isNotFound());
        mvc.perform(get("/api/driver/day?line=134&brigade=004&date=x")).andExpect(status().isBadRequest());
    }
}
