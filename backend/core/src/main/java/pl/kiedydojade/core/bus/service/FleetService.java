package pl.kiedydojade.core.bus.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import pl.kiedydojade.core.config.KiedyProperties;
import pl.kiedydojade.core.bus.port.FleetHistory;
import pl.kiedydojade.core.forecast.port.ForecastStore;
import pl.kiedydojade.core.forecast.port.Forecaster;
import pl.kiedydojade.domain.forecast.IssuedForecast;
import pl.kiedydojade.domain.timetable.TripSchedule;
import pl.kiedydojade.core.bus.tracking.LiveTracking;
import pl.kiedydojade.domain.bus.FleetBus;
import pl.kiedydojade.domain.enums.FleetSource;
import pl.kiedydojade.domain.enums.Language;
import pl.kiedydojade.domain.enums.Message;

/** What the map page shows: the fleet now or at a chosen moment, the routes, one vehicle or one stored trip. */
@Service
public class FleetService {
    private final LiveTracking tracking;
    private final FleetHistory history;
    private final Forecaster forecaster;
    private final ForecastStore forecasts;
    private final KiedyProperties props;
    private final Clock clock;

    public FleetService(LiveTracking tracking, FleetHistory history, Forecaster forecaster, ForecastStore forecasts,
                        KiedyProperties props, Clock clock) {
        this.tracking = tracking;
        this.history = history;
        this.forecaster = forecaster;
        this.forecasts = forecasts;
        this.props = props;
        this.clock = clock;
    }

    public WebJson.LiveSnapshot live(Language lang) {
        return Presenter.live(tracking.state(), props.lines(), clock.instant(), props.filters().maxAgeS() * 2,
                props.matching().signalLostShownMin() * 60, props.pollInterval(), lang);
    }

    /** {@code source}: a {@link FleetSource} code; {@code null}: the past is recorded and the future is the schedule. */
    public WebJson.AtSnapshot at(Instant at, String source, Language lang) {
        FleetSource mode = FleetSource.choose(source, at.isAfter(clock.instant()));
        boolean schedule = mode == FleetSource.SCHEDULE;
        var buses = schedule ? history.scheduledAt(at) : history.recordedAt(at);
        Message note = buses.isEmpty()
                ? (schedule ? Message.NO_SCHEDULE_AT : Message.NO_POSITIONS_AT)
                : schedule ? Message.SCHEDULE_AT : Message.RECORDED_AT;
        return Presenter.at(at, mode.code(), note.text(lang), buses);
    }

    /**
     * {@code count} moments {@code step} seconds apart from {@code from}, each recorded until "now", then the schedule.
     * The recorded moments are read together, and so are the scheduled ones: at most two batches, not one query per moment.
     */
    public WebJson.Frames frames(Instant from, int step, int count, String source, Language lang) {
        Instant now = clock.instant();
        List<Instant> moments = new ArrayList<>();
        List<FleetSource> modes = new ArrayList<>();
        List<Instant> recorded = new ArrayList<>();
        List<Instant> scheduled = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Instant t = from.plusSeconds((long) i * step);
            FleetSource mode = FleetSource.choose(source, t.isAfter(now));
            moments.add(t);
            modes.add(mode);
            (mode == FleetSource.SCHEDULE ? scheduled : recorded).add(t);
        }
        Iterator<List<FleetBus>> recordedBuses = (recorded.isEmpty() ? List.<List<FleetBus>>of()
                : history.recordedAt(recorded)).iterator();
        Iterator<List<FleetBus>> scheduledBuses = (scheduled.isEmpty() ? List.<List<FleetBus>>of()
                : history.scheduledAt(scheduled)).iterator();
        List<Presenter.Moment> frames = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            FleetSource mode = modes.get(i);
            var buses = mode == FleetSource.SCHEDULE ? scheduledBuses.next() : recordedBuses.next();
            frames.add(new Presenter.Moment(moments.get(i).getEpochSecond(), mode.code(), buses));
        }
        return Presenter.frames(step, Message.PLAYBACK.text(lang), frames);
    }

    /** The routes of these lines, for the map; {@code lines} null: of all lines. */
    public WebJson.Routes routes(Collection<String> lines) {
        var tt = tracking.state().timetable();
        return tt == null ? new WebJson.Routes(List.of()) : Presenter.routes(tt, lines);
    }

    /** Empty when the vehicle is not matched to a trip. The stops it has not passed yet get a forecast from now,
     *  unless the bus is silent: nobody knows where it is. */
    public Optional<WebJson.VehicleDetail> vehicle(String vehicle, Language lang) {
        Instant now = clock.instant();
        return tracking.progress(vehicle).map(p -> {
            TripSchedule trip = Presenter.schedule(p);
            return Presenter.detail(p, seq -> p.lostSince() != null ? null : forecaster.forecast(trip, seq, now).orElse(null), issuedBySeq(p), lang);
        });
    }

    /** What was forecast earlier for each stop of the trip, by stop sequence; nothing if the store fails (an extra). */
    private java.util.function.IntFunction<List<IssuedForecast>> issuedBySeq(LiveTracking.TripProgress p) {
        try {
            var bySeq = forecasts.ofTrip(p.trip().serviceDate(), p.trip().tripId()).stream()
                    .collect(java.util.stream.Collectors.groupingBy(IssuedForecast::seq));
            return seq -> bySeq.getOrDefault(seq, List.of());
        } catch (RuntimeException e) {
            return seq -> List.of();
        }
    }

    /**
     * A stored trip's stops with the passages measured up to {@code at}; empty when the trip is not stored.
     * {@code anyDay} false (the public page): forecasts only for a moment of today or yesterday. A forecast needs its
     * day's typical times, a heavy computation of which two days are kept, so other dates must not be able to ask for it.
     */
    public Optional<WebJson.VehicleDetail> trip(String tripId, Instant at, boolean anyDay, Language lang) {
        java.time.LocalDate day = pl.kiedydojade.domain.time.Times.local(at).toLocalDate();
        boolean forecasted = anyDay || (!day.isAfter(today()) && !day.isBefore(today().minusDays(1)));
        return history.tripAt(tripId, at).map(trip -> Presenter.tripDetail(trip, seq -> {
            // only stops the bus has not passed yet (by that moment) get a forecast
            boolean passed = trip.stops().stream().anyMatch(s -> s.seq() == seq && s.actual() != null);
            return passed || !forecasted ? null : forecaster.forecast(trip, seq, at).orElse(null);
        }, lang));
    }

    /** A vehicle's service day (today's in the city when {@code day} is null): every trip it ran, stop by stop. */
    public WebJson.VehicleDay vehicleDay(String vehicle, java.time.LocalDate day) {
        java.time.LocalDate d = day != null ? day : today();
        return Presenter.vehicleDay(vehicle, d, history.vehicleDay(vehicle, d));
    }

    /** All the brigades of a line on a service day (today's when {@code day} is null). */
    public WebJson.LineDay lineDay(String line, java.time.LocalDate day) {
        java.time.LocalDate d = day != null ? day : today();
        return Presenter.lineDay(line, d, history.lineDay(line, d));
    }

    /** The vehicles that ran on a service day (today's when {@code day} is null). */
    public WebJson.DayVehicles vehiclesOn(java.time.LocalDate day) {
        java.time.LocalDate d = day != null ? day : today();
        return Presenter.dayVehicles(d, history.vehiclesOn(d));
    }

    private java.time.LocalDate today() {
        return pl.kiedydojade.domain.time.Times.local(clock.instant()).toLocalDate();
    }
}
