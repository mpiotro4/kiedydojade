package pl.kiedydojade.adapter.cityapi.bus;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import pl.kiedydojade.adapter.cityapi.ApiError;
import pl.kiedydojade.adapter.cityapi.ApiJson;
import pl.kiedydojade.domain.bus.Lines;
import pl.kiedydojade.domain.bus.Poll;
import pl.kiedydojade.domain.bus.Reading;
import pl.kiedydojade.domain.bus.RtVehicle;
import pl.kiedydojade.core.bus.port.PositionSource;

/**
 * The live city data: bus and tram positions from the ZTM open-data API (POST with the API key, retried), plus the
 * GTFS-RT trips from mkuran.pl as a best-effort cross-check that must never block the main pipeline.
 */
public final class LivePositionSource implements PositionSource {
    private static final Logger log = LoggerFactory.getLogger(LivePositionSource.class);

    private final RestClient http;
    private final String apiUrl;
    private final String apiKey;
    private final String rtUrl;
    private final Set<String> lines;
    private final Clock clock;
    private final int attempts;
    private final long backoffMs;

    public LivePositionSource(String apiUrl, String apiKey, String rtUrl, Set<String> lines, Clock clock) {
        this(apiUrl, apiKey, rtUrl, lines, clock, 3, 2000);
    }

    LivePositionSource(String apiUrl, String apiKey, String rtUrl, Set<String> lines, Clock clock, int attempts,
                       long backoffMs) {
        var factory = new JdkClientHttpRequestFactory();
        factory.setReadTimeout(Duration.ofSeconds(20));
        this.http = RestClient.builder().requestFactory(factory).build();
        this.apiUrl = apiUrl;
        this.apiKey = apiKey;
        this.rtUrl = rtUrl;
        this.lines = lines;
        this.clock = clock;
        this.attempts = attempts;
        this.backoffMs = backoffMs;
    }

    @Override
    public Poll fetch() {
        java.util.List<Reading> readings = fetchPositions();
        Map<String, RtVehicle> rt = fetchRt();
        return new Poll(readings, rt, clock.instant());
    }

    /** the API's vehicle types: each is a request of its own */
    private static final int BUSES = 1;
    private static final int TRAMS = 2;

    /** Buses and, if any tram line is collected, trams. A failed tram request does not lose the buses of this poll. */
    private java.util.List<Reading> fetchPositions() {
        var readings = new java.util.ArrayList<>(fetchPositions(BUSES, attempts));
        if (lines.stream().anyMatch(Lines::isTram)) {
            try {
                readings.addAll(fetchPositions(TRAMS, attempts));
            } catch (ApiError e) {
                log.warn("No trams in this poll: {}", e.getMessage());
            }
        }
        return readings;
    }

    private java.util.List<Reading> fetchPositions(int type, int attempts) {
        Exception last = null;
        for (int i = 0; i < attempts; i++) {
            try {
                String body = http.post().uri(apiUrl).header("Authorization", apiKey)
                        .contentType(MediaType.APPLICATION_JSON).body("{\"type\":" + type + "}").retrieve().body(String.class);
                var readings = Payloads.parsePositions(ApiJson.MAPPER.readTree(body), lines);
                log.debug("ZTM API type {}: {} readings ({} bytes, attempt {})", type, readings.size(), body.length(), i + 1);
                return readings;
            } catch (Exception e) {
                last = e;
                log.warn("ZTM API type {} attempt {}/{} failed: {}", type, i + 1, attempts, describe(e));
                if (i + 1 < attempts) {
                    try {
                        Thread.sleep(backoffMs * (i + 1));
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        }
        throw new ApiError("ZTM API failed after " + attempts + " attempts: " + describe(last), last);
    }

    /** An error in one short line: an HTTP error's own message carries the whole body, which here is a page of HTML. */
    static String describe(Exception e) {
        if (e instanceof RestClientResponseException http) {
            return "HTTP " + http.getStatusCode().value();
        }
        String text = String.valueOf(e).replaceAll("\\s+", " ");
        return text.length() <= 200 ? text : text.substring(0, 200) + "…";
    }

    private Map<String, RtVehicle> fetchRt() {
        try {
            String body = http.get().uri(rtUrl).retrieve().body(String.class);
            var rt = Payloads.parseRt(ApiJson.MAPPER.readTree(body));
            log.debug("GTFS-RT: {} vehicles", rt.size());
            return rt;
        } catch (Exception e) {
            log.warn("GTFS-RT fetch failed: {}", e.toString());
            return Map.of();
        }
    }
}
