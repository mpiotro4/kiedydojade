package pl.kiedydojade.adapter.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;
import pl.kiedydojade.core.config.KiedyProperties;

/**
 * Caps the endpoints that query the database hard (playback, a chosen moment, a stored trip, the timetable, the
 * trip planner, the parking chart, a bus's or a line's day, agreement, the heatmap): at most {@code kiedy.web.heavy-requests} at once, more are answered 503
 * at once instead of queueing for a connection; at most {@code heavy-requests-per-client} from one client address,
 * more are answered 429. Both with Retry-After. The heatmap's opening view, ready in memory, is answered before this
 * filter and not counted (UsualHeatmapFilter). The cheap endpoints ({@code /api/live}, the pages) are not counted, nor is diagnostics ({@code /api/diag}): only the
 * owner gets to it (behind Caddy's password), and a few reloads of the page must not end in 429.
 */
@Component
public class HeavyRequestLimit extends OncePerRequestFilter {
    static final List<String> HEAVY = List.of("/api/frames", "/api/at", "/api/trip", "/api/dev/trip", "/api/schedule",
            "/api/dev/schedule", "/api/vehicles",
            "/api/plan", "/api/parking/chart", "/api/agreement", "/api/segments/heat");
    static final String RETRY_AFTER_S = "3";

    private final Semaphore all;
    private final int perClient;
    private final ConcurrentHashMap<String, AtomicInteger> byClient = new ConcurrentHashMap<>();

    public HeavyRequestLimit(KiedyProperties props) {
        this.all = new Semaphore(props.web().heavyRequests());
        this.perClient = props.web().heavyRequestsPerClient();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // decoded, as the app routes it: "/api/%61t" is "/api/at" and counts as one
        String path = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
        // of one vehicle only the whole day is heavy: its current state is polled by the map
        boolean vehicleDay = path.startsWith("/api/vehicle/") && path.endsWith("/day");
        // the planner's list of stops is ready in memory; a page asks for it and for connections together
        if (path.equals("/api/plan/stops")) {
            return true;
        }
        boolean lineDay = path.startsWith("/api/line/");
        return !vehicleDay && !lineDay && HEAVY.stream().noneMatch(p -> path.equals(p) || path.startsWith(p + "/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String client = client(request);
        AtomicInteger mine = byClient.computeIfAbsent(client, k -> new AtomicInteger());
        if (mine.incrementAndGet() > perClient) {
            release(client, mine);
            refuse(response, HttpStatus.TOO_MANY_REQUESTS);
            return;
        }
        try {
            if (!all.tryAcquire()) {
                refuse(response, HttpStatus.SERVICE_UNAVAILABLE);
                return;
            }
            try {
                chain.doFilter(request, response);
            } finally {
                all.release();
            }
        } finally {
            release(client, mine);
        }
    }

    /** The client's address: the last X-Forwarded-For entry is the one Caddy added, else the connection's. */
    static String client(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            String[] hops = forwarded.split(",");
            return hops[hops.length - 1].trim();
        }
        return request.getRemoteAddr();
    }

    private void release(String client, AtomicInteger mine) {
        if (mine.decrementAndGet() <= 0) {
            byClient.remove(client, mine);
        }
    }

    private static void refuse(HttpServletResponse response, HttpStatus status) throws IOException {
        response.setStatus(status.value());
        response.setHeader(HttpHeaders.RETRY_AFTER, RETRY_AFTER_S);
        response.setContentType("text/plain;charset=UTF-8");
        response.getWriter().write(status == HttpStatus.TOO_MANY_REQUESTS
                ? "too many requests at once from this address, try again in a moment"
                : "the server is busy, try again in a moment");
    }
}
