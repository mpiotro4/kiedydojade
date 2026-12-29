package pl.kiedydojade.adapter.web.bus;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
import pl.kiedydojade.adapter.cityapi.bus.RecordingPositionSource;
import pl.kiedydojade.adapter.gtfs.GtfsTimetableSource;
import pl.kiedydojade.adapter.web.AssetCache;
import pl.kiedydojade.core.config.KiedyProperties;
import pl.kiedydojade.core.bus.service.AgreementService;
import pl.kiedydojade.core.bus.service.FleetService;
import pl.kiedydojade.core.map.service.MapService;
import pl.kiedydojade.domain.bus.AgreementStats;
import pl.kiedydojade.domain.bus.FilterSettings;
import pl.kiedydojade.domain.bus.Observation;
import pl.kiedydojade.domain.bus.TrackerSettings;
import pl.kiedydojade.domain.bus.FleetBus;
import pl.kiedydojade.core.bus.port.FleetHistory;
import pl.kiedydojade.core.bus.port.ObservationStore;
import pl.kiedydojade.core.bus.tracking.LiveTracking;
import pl.kiedydojade.support.TestData;

/** Endpoints and static files, on a LiveTracking that replayed the first polls of a recording. */
@WebMvcTest(WebController.class)
@EnableConfigurationProperties(KiedyProperties.class)
@Import({WebControllerTest.Beans.class, AssetCache.class, FleetService.class, MapService.class, AgreementService.class})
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

        /** Remembers the moment it was asked about; returns one bus, so the endpoint's JSON can be checked. */
        static final java.util.List<Instant> ASKED = new java.util.ArrayList<>();

        /** A model that predicts 5 minutes after the timetable for any stop, so the JSON shape can be checked. */
        @Bean
        pl.kiedydojade.core.forecast.port.Forecaster forecaster() {
            return new pl.kiedydojade.core.forecast.port.Forecaster() {
                @Override
                public String version() {
                    return "test-model";
                }

                @Override
                public java.util.Optional<pl.kiedydojade.domain.forecast.Forecast> forecast(
                        pl.kiedydojade.domain.timetable.TripSchedule trip, int stopSeq, Instant asOf) {
                    var stop = trip.stops().stream().filter(s -> s.seq() == stopSeq).findFirst().orElseThrow();
                    return java.util.Optional.of(new pl.kiedydojade.domain.forecast.Forecast(
                            stop.scheduled().plusSeconds(300), stop.scheduled().plusSeconds(120),
                            stop.scheduled().plusSeconds(900), version()));
                }
            };
        }

        @Bean
        FleetHistory history() {
            return new FleetHistory() {
                /** 1710 on 2026-12-06: two stops of t1 (the second with a forecast it missed), then one of t2. */
                @Override
                public List<LinePassage> lineDay(String line, java.time.LocalDate day) {
                    return "134".equals(line) ? vehicleDay("1710", day).stream().map(p -> new LinePassage("1710", p)).toList()
                            : List.of();
                }

                @Override
                public List<pl.kiedydojade.domain.bus.VehiclePassage> vehicleDay(String vehicle, java.time.LocalDate day) {
                    if (!vehicle.equals("1710") || !day.equals(java.time.LocalDate.of(2026, 12, 6))) {
                        return List.of();
                    }
                    var d = day;
                    Instant a = Instant.parse("2026-12-06T11:00:00Z"), b = Instant.parse("2026-12-06T11:10:00Z"),
                            c = Instant.parse("2026-12-06T12:00:00Z");
                    return List.of(
                            new pl.kiedydojade.domain.bus.VehiclePassage(d, "t1", "134", "Olesin", "004", 1, "A 01", a,
                                    a.plusSeconds(60), 1, null, null, null),
                            new pl.kiedydojade.domain.bus.VehiclePassage(d, "t1", "134", "Olesin", "004", 2, "B 01", b,
                                    b.plusSeconds(480), 8, b.plusSeconds(300), b.plusSeconds(180), b.plusSeconds(420)),
                            new pl.kiedydojade.domain.bus.VehiclePassage(d, "t2", "134", "Żerań FSO", "004", 1, "C 01", c,
                                    c.plusSeconds(120), 2, c.plusSeconds(120), c.plusSeconds(60), c.plusSeconds(240)));
                }

                @Override
                public List<DayRun> vehiclesOn(java.time.LocalDate day) {
                    return List.of(new DayRun("134", "004", "1710", Instant.parse("2026-12-06T11:00:00Z"),
                            Instant.parse("2026-12-06T12:02:00Z")));
                }

                private FleetBus bus(Instant at, String vehicle, Double delay) {
                    return new FleetBus("134", "004", vehicle, 52.3, 21.0, at, "t1", "Olesin", "0", "confirmed", delay,
                            "Żerań FSO 03", delay == null ? null : at.minusSeconds(60), delay == null ? null : at);
                }

                @Override
                public List<FleetBus> recordedAt(Instant at) {
                    ASKED.add(at);
                    return List.of(bus(at, "1710", 2.5));
                }

                @Override
                public java.util.Optional<pl.kiedydojade.domain.timetable.TripSchedule> tripAt(String tripId, Instant at) {
                    if (!tripId.equals("t1")) {
                        return java.util.Optional.empty();
                    }
                    var stop = new pl.kiedydojade.domain.timetable.TripSchedule.Stop(1, "s1", "Żerań FSO 03", false, 52.3, 21.0,
                            at, at.plusSeconds(90), "dwell", 1.5);
                    var later = new pl.kiedydojade.domain.timetable.TripSchedule.Stop(2, "s2", "Metro", true, 52.31, 21.01,
                            at.plusSeconds(600), null, null, null);
                    return java.util.Optional.of(new pl.kiedydojade.domain.timetable.TripSchedule("t1", "134", "Olesin", "0",
                            "004", List.of(stop, later)));
                }

                @Override
                public List<FleetBus> scheduledAt(Instant at) {
                    ASKED.add(at);
                    return List.of(bus(at, null, null));
                }
            };
        }

        /** One earlier forecast for every stop of the live trip (whatever the GTFS sequence numbers are). */
        @Bean
        pl.kiedydojade.core.forecast.port.ForecastStore forecastStore() {
            return new pl.kiedydojade.core.forecast.port.ForecastStore() {
                @Override
                public void save(List<pl.kiedydojade.domain.forecast.IssuedForecast> forecasts) {}

                @Override
                public List<pl.kiedydojade.domain.forecast.IssuedForecast> ofTrip(java.time.LocalDate day, String tripId) {
                    if (!day.equals(java.time.LocalDate.of(2026, 12, 6)) || !tripId.equals("2026-12-06:134:NdS:2:1225")) {
                        return List.of();
                    }
                    var issued = Instant.parse("2026-12-06T11:30:00Z");
                    return java.util.stream.IntStream.rangeClosed(0, 100).mapToObj(seq ->
                            new pl.kiedydojade.domain.forecast.IssuedForecast(issued, day, tripId, seq, "test-model",
                                    issued.plusSeconds(900), issued.plusSeconds(840), issued.plusSeconds(1020))).toList();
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
                .andExpect(jsonPath("$.vehicles[?(@.vehicle=='1710')].en_route_min").isNotEmpty())
                .andExpect(jsonPath("$.vehicles[?(@.vehicle=='1710')].en_route_from").isNotEmpty())
                .andExpect(jsonPath("$.vehicles[0].rt_agrees").exists())
                .andExpect(jsonPath("$.unmatched").isEmpty())
                .andExpect(jsonPath("$.last_poll").exists())
                .andExpect(jsonPath("$.next_poll_in_s").isNumber());
    }

    @Test
    void aPastMomentIsAnsweredFromRecordedPositions() throws Exception {
        mvc.perform(get("/api/at").param("time", "2026-12-06T12:00")).andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("recorded"))
                .andExpect(jsonPath("$.at").value("2026-12-06 12:00:00"))   // no offset = Warsaw time
                .andExpect(jsonPath("$.buses[0].vehicle").value("1710"))
                .andExpect(jsonPath("$.buses[0].delay_min").value(2.5))
                .andExpect(jsonPath("$.buses[0].last_stop").value("Żerań FSO 03"));
        org.junit.jupiter.api.Assertions.assertEquals(Instant.parse("2026-12-06T11:00:00Z"),
                Beans.ASKED.getLast());
    }

    @Test
    void aFutureMomentIsTheScheduleAndSaysSo() throws Exception {
        mvc.perform(get("/api/at").param("time", "2026-12-07T08:00:00+01:00")).andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("schedule"))
                .andExpect(jsonPath("$.note").value(org.hamcrest.Matchers.containsString("nie prognoza")))
                .andExpect(jsonPath("$.buses[0].vehicle").doesNotExist())
                .andExpect(jsonPath("$.buses[0].delay_min").doesNotExist());
    }

    @Test
    void theNoteFollowsTheAcceptLanguageHeader() throws Exception {
        mvc.perform(get("/api/at").param("time", "2026-12-07T08:00:00+01:00").header("Accept-Language", "en-GB,en;q=0.9"))
                .andExpect(jsonPath("$.note").value(org.hamcrest.Matchers.containsString("not a forecast")));
    }

    @Test
    void thePastCanAlsoBeShownAsTheSchedule() throws Exception {
        mvc.perform(get("/api/at").param("time", "2026-12-06T12:00").param("source", "schedule"))
                .andExpect(jsonPath("$.mode").value("schedule"));
    }

    @Test
    void framesAreStepSecondsApartAndEachDecidesRecordedOrSchedule() throws Exception {
        // the clock is 2026-12-06 11:42:30Z: the first frame is before it, the third (+90 s) after it
        mvc.perform(get("/api/frames").param("time", "2026-12-06T12:41:00").param("step", "60").param("count", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.step_s").value(60))
                .andExpect(jsonPath("$.frames.length()").value(3))
                .andExpect(jsonPath("$.frames[0].t").value(Instant.parse("2026-12-06T11:41:00Z").getEpochSecond()))
                .andExpect(jsonPath("$.frames[1].t").value(Instant.parse("2026-12-06T11:42:00Z").getEpochSecond()))
                .andExpect(jsonPath("$.frames[0].mode").value("recorded"))
                .andExpect(jsonPath("$.frames[2].mode").value("schedule"))
                .andExpect(jsonPath("$.frames[0].buses[0][0]").value(0))
                .andExpect(jsonPath("$.frames[0].buses[0][9]").hasJsonPath())
                .andExpect(jsonPath("$.trips[0].vehicle").value("1710"));
    }

    @Test
    void framesRejectAnAbsurdRequest() throws Exception {
        mvc.perform(get("/api/frames").param("time", "2026-12-06T12:00").param("count", "5000"))
                .andExpect(status().isBadRequest());
        // the page asks for 40; more is refused (kiedy.web.max-frames)
        mvc.perform(get("/api/frames").param("time", "2026-12-06T12:00").param("count", "41"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/frames").param("time", "2026-12-06T12:00").param("count", "40"))
                .andExpect(status().isOk());
    }

    @Test
    void aStoredTripIsShownAsStopsWithWhatWasMeasured() throws Exception {
        mvc.perform(get("/api/trip").param("trip_id", "t1").param("time", "2026-12-06T12:00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.direction").value("Olesin"))
                .andExpect(jsonPath("$.points.length()").value(2))
                .andExpect(jsonPath("$.stops[0].delay_min").value(1.5))
                .andExpect(jsonPath("$.stops[0].actual").value("12:01:30"))
                .andExpect(jsonPath("$.stops[1].actual").doesNotExist())
                .andExpect(jsonPath("$.stops[1].request_stop").value(true))
                .andExpect(jsonPath("$.stops[0].forecast").doesNotExist())   // already passed: nothing to forecast
                .andExpect(jsonPath("$.stops[1].forecast.model").value("test-model"))
                .andExpect(jsonPath("$.stops[1].forecast.at").exists())
                .andExpect(jsonPath("$.stops[1].forecast.p10").exists());
        mvc.perform(get("/api/trip").param("trip_id", "nope").param("time", "2026-12-06T12:00"))
                .andExpect(status().isNotFound());
    }

    @Test
    void aBadTimeIsRejected() throws Exception {
        mvc.perform(get("/api/at").param("time", "jutro")).andExpect(status().isBadRequest());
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
                .andExpect(jsonPath("$.routes[1].stops.length()").value(34))
                // short and depot trips: their shapes come as variants, so a bus on one is on a drawn route
                .andExpect(jsonPath("$.routes[0].variants.length()").value(org.hamcrest.Matchers.greaterThan(0)))
                .andExpect(jsonPath("$.routes[0].variants[0][0].length()").value(2));
    }

    @Test
    void routesCanBeAskedForByLine() throws Exception {
        mvc.perform(get("/api/routes").param("lines", "134,999")).andExpect(status().isOk())
                .andExpect(jsonPath("$.routes.length()").value(2))
                .andExpect(jsonPath("$.routes[0].line").value("134"));
        mvc.perform(get("/api/routes").param("lines", "999")).andExpect(status().isOk())
                .andExpect(jsonPath("$.routes.length()").value(0));
    }

    @Test
    void vehicleDetailHasRouteAndStopPositions() throws Exception {
        mvc.perform(get("/api/vehicle/1710")).andExpect(status().isOk())
                .andExpect(jsonPath("$.trip_id").value("2026-12-06:134:NdS:2:1225"))
                .andExpect(jsonPath("$.points[0].length()").value(2))
                .andExpect(jsonPath("$.stops[0].scheduled").exists())
                .andExpect(jsonPath("$.stops[0].request_stop").exists())
                .andExpect(jsonPath("$.lost_since").isEmpty())
                .andExpect(jsonPath("$.gaps").isArray());
        mvc.perform(get("/api/vehicle/nobody")).andExpect(status().isNotFound());
    }

    @Test
    void aLiveVehicleGetsAForecastForTheStopsAheadOnly() throws Exception {
        mvc.perform(get("/api/vehicle/1710")).andExpect(status().isOk())
                .andExpect(jsonPath("$.stops[?(@.actual != null)]").isNotEmpty())
                .andExpect(jsonPath("$.stops[?(@.actual != null && @.forecast != null)]").isEmpty())
                .andExpect(jsonPath("$.stops[-1:].forecast.model").value(org.hamcrest.Matchers.hasItem("test-model")));
    }

    @Test
    void aLiveVehicleCarriesWhatWasForecastForItsStopsEarlier() throws Exception {
        mvc.perform(get("/api/vehicle/1710")).andExpect(status().isOk())
                .andExpect(jsonPath("$.stops[0].issued[0].model").value("test-model"))
                .andExpect(jsonPath("$.stops[0].issued[0].issued").value("12:30"))
                .andExpect(jsonPath("$.stops[0].issued[0].at").value("12:45"))
                .andExpect(jsonPath("$.stops[0].issued[0].p10").value("12:44"))
                .andExpect(jsonPath("$.stops[0].issued[0].p90").value("12:47"));
    }

    @Test
    void basemapFallsBackToDimmedOsmWithoutAKey() throws Exception {
        mvc.perform(get("/api/map")).andExpect(status().isOk())
                .andExpect(jsonPath("$.dimmed").value(true))
                .andExpect(jsonPath("$.max_native_zoom").value(19))
                .andExpect(jsonPath("$.url").value("https://tile.openstreetmap.org/{z}/{x}/{y}.png"));
    }

    @Test
    void agreementAndPagesAndStaticFiles() throws Exception {
        mvc.perform(get("/api/agreement")).andExpect(status().isOk()).andExpect(jsonPath("$.counts.total").value(0))
                .andExpect(jsonPath("$.by_status").isEmpty());
        mvc.perform(get("/api/agreement").param("since", "2026-12-06T11:00:00+00:00")).andExpect(status().isOk());
        for (String path : List.of("/dev", "/agreement", "/static/logo.png", "/static/favicon.png")) {
            mvc.perform(get(path)).andExpect(status().isOk());
        }
    }


    @Test
    void browsersKeepOnlyTheFilesNamedByTheirContent() throws Exception {
        mvc.perform(get("/static/assets/probe-abc123.js")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "max-age=31536000, public, immutable"));
        for (String path : List.of("/dev", "/static/logo.png")) {
            mvc.perform(get(path)).andExpect(status().isOk()).andExpect(header().doesNotExist("Cache-Control"));
        }
    }

    @Test
    void aVehiclesDayGroupsItsPassagesIntoTripsOnOneTimeAxis() throws Exception {
        mvc.perform(get("/api/vehicle/1710/day").param("date", "2026-12-06")).andExpect(status().isOk())
                .andExpect(jsonPath("$.vehicle").value("1710"))
                .andExpect(jsonPath("$.date").value("2026-12-06"))
                .andExpect(jsonPath("$.trips.length()").value(2))
                .andExpect(jsonPath("$.trips[0].trip_id").value("t1"))
                .andExpect(jsonPath("$.trips[0].direction").value("Olesin"))
                .andExpect(jsonPath("$.trips[0].stops.length()").value(2))
                .andExpect(jsonPath("$.trips[0].stops[0].t").value(721.0))          // 12:01 in Warsaw
                .andExpect(jsonPath("$.trips[0].stops[0].actual").value("12:01:00"))
                .andExpect(jsonPath("$.trips[0].stops[0].lo").doesNotExist())
                .andExpect(jsonPath("$.trips[0].stops[1].delay_min").value(8.0))
                .andExpect(jsonPath("$.trips[0].stops[1].lo").value(3.0))
                .andExpect(jsonPath("$.trips[0].stops[1].hi").value(7.0))
                .andExpect(jsonPath("$.trips[0].stops[1].mid").value(5.0))
                .andExpect(jsonPath("$.trips[0].stops[1].hit").value(false))
                .andExpect(jsonPath("$.trips[1].stops[0].hit").value(true));
    }

    @Test
    void aVehicleThatDidNotRunHasNoTrips() throws Exception {
        mvc.perform(get("/api/vehicle/1710/day").param("date", "2026-12-05")).andExpect(status().isOk())
                .andExpect(jsonPath("$.trips").isEmpty());
        mvc.perform(get("/api/vehicle/1710/day").param("date", "6 grudnia")).andExpect(status().isBadRequest());
    }

    @Test
    void aLinesDayGroupsItsPassagesByBrigadeAndVehicle() throws Exception {
        mvc.perform(get("/api/line/134/day").param("date", "2026-12-06")).andExpect(status().isOk())
                .andExpect(jsonPath("$.line").value("134"))
                .andExpect(jsonPath("$.runs.length()").value(1))
                .andExpect(jsonPath("$.runs[0].vehicle").value("1710"))
                .andExpect(jsonPath("$.runs[0].trips.length()").value(2))
                .andExpect(jsonPath("$.runs[0].trips[0].stops.length()").value(2));
        mvc.perform(get("/api/line/999/day").param("date", "2026-12-06")).andExpect(status().isOk())
                .andExpect(jsonPath("$.runs").isEmpty());
    }

    @Test
    void theVehiclesOfADayAreListedWithTheirLines() throws Exception {
        mvc.perform(get("/api/vehicles")).andExpect(status().isOk())
                .andExpect(jsonPath("$.date").value("2026-12-06"))    // today by the fixed clock
                .andExpect(jsonPath("$.vehicles[0].line").value("134"))
                .andExpect(jsonPath("$.vehicles[0].brigade").value("004"))
                .andExpect(jsonPath("$.vehicles[0].vehicle").value("1710"))
                .andExpect(jsonPath("$.vehicles[0].from").value("12:00"))   // Warsaw time
                .andExpect(jsonPath("$.vehicles[0].to").value("13:02"));
    }
}
