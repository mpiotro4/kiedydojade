package pl.kiedydojade.adapter.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import pl.kiedydojade.core.config.KiedyProperties;

/** A request made while another is still running (from inside the filter chain) shows what is let through. */
class HeavyRequestLimitTest {
    private static HeavyRequestLimit limit(int all, int perClient) {
        var web = new KiedyProperties.Web(all, perClient, 1, Duration.ofSeconds(1), 40);
        return new HeavyRequestLimit(new KiedyProperties(null, null, null, null, null, null, null, null, null, 0,
                false, null, null, null, null, web, null));
    }

    private static MockHttpServletRequest request(String path, String client) {
        var r = new MockHttpServletRequest("GET", path);
        r.addHeader("X-Forwarded-For", client);
        return r;
    }

    /** Runs {@code outer}; while it is in the chain, runs {@code inner} and records its status. */
    private static List<Integer> nested(HeavyRequestLimit limit, MockHttpServletRequest outer, MockHttpServletRequest inner)
            throws Exception {
        List<Integer> statuses = new ArrayList<>();
        var innerResponse = new MockHttpServletResponse();
        var outerResponse = new MockHttpServletResponse();
        limit.doFilter(outer, outerResponse, (req, res) -> {
            try {
                limit.doFilter(inner, innerResponse, new MockFilterChain());
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        statuses.add(outerResponse.getStatus());
        statuses.add(innerResponse.getStatus());
        if (innerResponse.getStatus() != 200) {
            assertThat(innerResponse.getHeader("Retry-After")).isEqualTo(HeavyRequestLimit.RETRY_AFTER_S);
        }
        return statuses;
    }

    @Test
    void aSecondRequestFromTheSameClientOverItsShareGets429() throws Exception {
        var limit = limit(10, 1);
        assertThat(nested(limit, request("/api/frames", "1.2.3.4"), request("/api/at", "1.2.3.4")))
                .containsExactly(200, 429);
        // another client is let through meanwhile
        assertThat(nested(limit, request("/api/frames", "1.2.3.4"), request("/api/at", "5.6.7.8")))
                .containsExactly(200, 200);
    }

    @Test
    void overTheServerWideLimitGets503() throws Exception {
        var limit = limit(1, 5);
        assertThat(nested(limit, request("/api/frames", "1.2.3.4"), request("/api/schedule", "5.6.7.8")))
                .containsExactly(200, 503);
    }

    @Test
    void anEncodedPathCountsAsTheSameEndpoint() throws Exception {
        assertThat(nested(limit(1, 5), request("/api/frames", "1.2.3.4"), request("/api/%61t", "5.6.7.8")))
                .containsExactly(200, 503);
    }

    @Test
    void thePlannersConnectionsAreCountedButItsListOfStopsIsNot() throws Exception {
        assertThat(nested(limit(1, 5), request("/api/frames", "1.2.3.4"), request("/api/plan", "5.6.7.8")))
                .containsExactly(200, 503);
        assertThat(nested(limit(1, 1), request("/api/plan", "1.2.3.4"), request("/api/plan/stops", "1.2.3.4")))
                .containsExactly(200, 200);
    }

    @Test
    void cheapEndpointsAreNotCounted() throws Exception {
        var limit = limit(1, 1);
        assertThat(nested(limit, request("/api/frames", "1.2.3.4"), request("/api/live", "1.2.3.4")))
                .containsExactly(200, 200);
        assertThat(nested(limit, request("/api/frames", "1.2.3.4"), request("/", "1.2.3.4")))
                .containsExactly(200, 200);
    }

    @Test
    void aBussDayIsCountedButNotItsCurrentState() throws Exception {
        assertThat(nested(limit(1, 5), request("/api/frames", "1.2.3.4"), request("/api/vehicle/1001/day", "5.6.7.8")))
                .containsExactly(200, 503);
        assertThat(nested(limit(1, 5), request("/api/frames", "1.2.3.4"), request("/api/vehicle/1001", "5.6.7.8")))
                .containsExactly(200, 200);
    }

    @Test
    void diagnosticsIsNotCounted() throws Exception {
        var limit = limit(1, 1);
        for (String path : List.of("/api/diag", "/api/diag/logs")) {
            assertThat(nested(limit, request("/api/frames", "1.2.3.4"), request(path, "1.2.3.4")))
                    .containsExactly(200, 200);
        }
    }

    @Test
    void theLimitIsGivenBackWhenARequestEnds() throws Exception {
        var limit = limit(1, 1);
        for (int i = 0; i < 3; i++) {
            var response = new MockHttpServletResponse();
            limit.doFilter(request("/api/frames", "1.2.3.4"), response, new MockFilterChain());
            assertThat(response.getStatus()).isEqualTo(200);
        }
    }

    @Test
    void theClientIsTheAddressTheNearestProxyAdded() {
        assertThat(HeavyRequestLimit.client(request("/api/at", "9.9.9.9, 1.2.3.4"))).isEqualTo("1.2.3.4");
        var direct = new MockHttpServletRequest("GET", "/api/at");
        direct.setRemoteAddr("10.0.0.7");
        assertThat(HeavyRequestLimit.client(direct)).isEqualTo("10.0.0.7");
    }
}
