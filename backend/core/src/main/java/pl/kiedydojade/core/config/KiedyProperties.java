package pl.kiedydojade.core.config;

import java.time.Duration;
import java.time.LocalTime;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import pl.kiedydojade.domain.bus.FilterSettings;
import pl.kiedydojade.domain.bus.TrackerSettings;
import pl.kiedydojade.domain.forecast.ErrorBand;
import pl.kiedydojade.domain.forecast.ForecastSettings;
import pl.kiedydojade.core.bus.tracking.LiveTracking;

/** Everything configurable, from application.yml. The API keys come from the environment or a .env file. */
@ConfigurationProperties("kiedy")
public record KiedyProperties(
        List<String> lines,
        List<Hours> collectionHours,      // empty = all day
        Duration pollInterval,
        String ztmApiUrl,
        String ztmApiKey,
        String gtfsRtUrl,                 // used only to cross-check our matching
        String gtfsDir,
        String gtfsUrl,                   // where the GTFS zip is downloaded from
        String gtfsRefreshCron,           // when it is downloaded again (Spring cron, Europe/Warsaw)
        int timetableDaysAhead,           // how many coming days of the timetable are saved to the database
        boolean timetableSaveAtStart,     // also save them shortly after every start (otherwise only after the nightly refresh)
        Filters filters,
        Matching matching,
        Basemap basemap,
        Parking parking,
        Web web,
        Forecast forecast) {

    /** Without a {@code kiedy.web} section the defaults of {@link Web#DEFAULT} apply. */
    public KiedyProperties {
        if (web == null) {
            web = Web.DEFAULT;
        }
    }

    /**
     * Limits that keep page requests from overloading the server.
     * {@code heavyRequests}: the expensive endpoints (playback, a chosen moment, timetable, agreement) served at once;
     * more get 503 with Retry-After. {@code heavyRequestsPerClient}: the same per client address; more get 429.
     * {@code dbPool}: connections of the page requests' own pool, apart from the one the poll and the nightly jobs use.
     * {@code statementTimeout}: a page query running longer is cancelled. {@code maxFrames}: the most moments one
     * playback request may ask for.
     */
    public record Web(int heavyRequests, int heavyRequestsPerClient, int dbPool, Duration statementTimeout,
                      int maxFrames) {
        public static final Web DEFAULT = new Web(4, 2, 5, Duration.ofSeconds(10), 40);
    }

    /** The segment model's parameters (see {@link ForecastSettings}); missing from the configuration: the defaults. */
    public record Forecast(int historyDays, int minCrossings, double liveWindowMin, double liveAgeTauMin,
                           double horizonTauMin, boolean holdEarly,
                           List<ErrorBand> rangeBands, Recording recording) {}

    /**
     * Which forecasts are kept in {@code forecasts}: every {@code interval} the stops ahead are forecast, and those
     * about {@code horizonsMin} minutes away are stored.
     */
    public record Recording(boolean enabled, Duration interval, List<Integer> horizonsMin) {}

    public Recording forecastRecording() {
        var r = forecast == null ? null : forecast.recording();
        return new Recording(r == null || r.enabled(), r == null || r.interval() == null ? Duration.ofMinutes(5)
                : r.interval(), r == null || r.horizonsMin() == null || r.horizonsMin().isEmpty()
                ? List.of(5, 15, 30, 60) : r.horizonsMin());
    }

    public ForecastSettings forecastSettings() {
        return forecast == null ? ForecastSettings.DEFAULTS
                : new ForecastSettings(forecast.historyDays(), forecast.minCrossings(), forecast.liveWindowMin(),
                        forecast.liveAgeTauMin(), forecast.horizonTauMin(), forecast.holdEarly(),
                        forecast.rangeBands());
    }

    /** Free parking spaces: the city dataset URL (without the key), whether to collect it, and how often. */
    public record Parking(boolean enabled, String url, Duration pollInterval) {}

    public record Hours(LocalTime from, LocalTime to) {}

    public record Filters(double maxAgeS, double maxSpeedKmh, int maxConsecutiveJumps) {}

    public record Matching(double maxDistM, double preMin, double postMin, double minMoveM, double stopRadiusM,
                           double terminusRadiusM, double dwellMinS, double parkedMoveM, int historyLen,
                           double backwardsWindowS, double stickyPostMin, double maxEarlyMin, double earlyWeight,
                           double maxProgressKmh, double signalLostS, double signalLostShownMin) {}

    /** CARTO needs a key (the browser uses it, so it is visible in the page); without one the OSM fallback is shown dimmed. */
    public record Basemap(String cartoApiKey, Tiles keyed, Tiles fallback) {
        /** maxNativeZoom: the deepest zoom the provider serves; Leaflet enlarges those tiles past it. */
        public record Tiles(String url, String subdomains, String attribution, int maxNativeZoom) {}
    }

    public FilterSettings filterSettings() {
        return new FilterSettings(filters.maxAgeS(), filters.maxSpeedKmh(), filters.maxConsecutiveJumps());
    }

    public TrackerSettings trackerSettings() {
        return new TrackerSettings(matching.maxDistM(), matching.preMin(), matching.postMin(), matching.minMoveM(),
                matching.stopRadiusM(), matching.terminusRadiusM(), matching.dwellMinS(), matching.parkedMoveM(),
                matching.historyLen(), matching.backwardsWindowS(), matching.stickyPostMin(),
                matching.maxEarlyMin(), matching.earlyWeight(), matching.maxProgressKmh(),
                matching.signalLostS());
    }

    public List<LiveTracking.Window> windows() {
        return collectionHours == null ? List.of()
                : collectionHours.stream().map(h -> new LiveTracking.Window(h.from(), h.to())).toList();
    }
}
