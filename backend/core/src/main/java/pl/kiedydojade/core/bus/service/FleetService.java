package pl.kiedydojade.core.bus.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import pl.kiedydojade.core.config.KiedyProperties;
import pl.kiedydojade.core.bus.port.FleetHistory;
import pl.kiedydojade.core.forecast.port.Forecaster;
import pl.kiedydojade.core.bus.tracking.LiveTracking;
import pl.kiedydojade.domain.enums.FleetSource;

/** What the map page shows: the fleet now or at a chosen moment, the routes, one vehicle or one stored trip. */
@Service
public class FleetService {
    private final LiveTracking tracking;
    private final FleetHistory history;
    private final Forecaster forecaster;
    private final KiedyProperties props;
    private final Clock clock;

    public FleetService(LiveTracking tracking, FleetHistory history, Forecaster forecaster, KiedyProperties props,
                        Clock clock) {
        this.tracking = tracking;
        this.history = history;
        this.forecaster = forecaster;
        this.props = props;
        this.clock = clock;
    }

    public WebJson.LiveSnapshot live() {
        return Presenter.live(tracking.state(), props.lines(), clock.instant(), props.filters().maxAgeS() * 2, props.pollInterval());
    }

    /** {@code source}: a {@link FleetSource} code; {@code null}: the past is recorded and the future is the schedule. */
    public WebJson.AtSnapshot at(Instant at, String source) {
        FleetSource mode = FleetSource.choose(source, at.isAfter(clock.instant()));
        boolean schedule = mode == FleetSource.SCHEDULE;
        var buses = schedule ? history.scheduledAt(at) : history.recordedAt(at);
        String note = buses.isEmpty()
                ? (schedule ? "Brak rozkładu zapisanego dla tej chwili." : "Brak zapisanych pozycji w tej chwili.")
                : schedule ? "Rozkład (nie prognoza): pozycje wyliczone z godzin odjazdów, po prostej między przystankami."
                : "Zapisane pozycje; opóźnienie z ostatniego przystanku przed tą chwilą.";
        return Presenter.at(at, mode.code(), note, buses);
    }

    /** {@code count} moments {@code step} seconds apart from {@code from}, each recorded until "now", then the schedule. */
    public WebJson.Frames frames(Instant from, int step, int count, String source) {
        Instant now = clock.instant();
        List<WebJson.Frame> frames = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Instant t = from.plusSeconds((long) i * step);
            FleetSource mode = FleetSource.choose(source, t.isAfter(now));
            var buses = mode == FleetSource.SCHEDULE ? history.scheduledAt(t) : history.recordedAt(t);
            frames.add(new WebJson.Frame(t.getEpochSecond(), mode.code(),
                    buses.stream().map(Presenter::atBus).toList()));
        }
        return new WebJson.Frames(step, "Odtwarzanie: pozycje zapisane do chwili obecnej, dalej rozkład (nie prognoza).",
                frames);
    }

    public WebJson.Routes routes() {
        var tt = tracking.state().timetable();
        return tt == null ? new WebJson.Routes(List.of()) : Presenter.routes(tt);
    }

    /** Empty when the vehicle is not matched to a trip. */
    public Optional<WebJson.VehicleDetail> vehicle(String vehicle) {
        return tracking.progress(vehicle).map(Presenter::detail);
    }

    /** A stored trip's stops with the passages measured up to {@code at}; empty when the trip is not stored. */
    public Optional<WebJson.VehicleDetail> trip(String tripId, Instant at) {
        return history.tripAt(tripId, at).map(trip -> Presenter.tripDetail(trip, seq -> {
            // only stops the bus has not passed yet (by that moment) get a forecast
            boolean passed = trip.stops().stream().anyMatch(s -> s.seq() == seq && s.actual() != null);
            return passed ? null : forecaster.forecast(trip, seq, at).orElse(null);
        }));
    }
}
