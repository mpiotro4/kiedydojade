package pl.kiedydojade.adapter.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class PathParametersFilterTest {
    private static int status(String path) throws Exception {
        var response = new MockHttpServletResponse();
        new PathParametersFilter().doFilter(new MockHttpServletRequest("GET", path), response, new MockFilterChain());
        return response.getStatus();
    }

    @Test
    void pathsWithParametersAreRefused() throws Exception {
        assertThat(status("/api/diag;x")).isEqualTo(404);
        assertThat(status("/static/..;/api/diag")).isEqualTo(404);
        assertThat(status("/api/diag")).isEqualTo(200);
    }
}
