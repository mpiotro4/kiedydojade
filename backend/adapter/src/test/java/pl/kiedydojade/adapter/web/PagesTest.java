package pl.kiedydojade.adapter.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class PagesTest {
    @AfterEach
    void forgetTheRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void theCanonicalAddressIsTheOneAskedFor() throws IOException {
        var request = new MockHttpServletRequest();
        request.addHeader("Host", "example.pl");
        request.addHeader("X-Forwarded-Proto", "https");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        var page = Pages.html("probe-page.html").getBody();

        assertEquals("<link rel=\"canonical\" href=\"https://example.pl/\">\n",
                page.getContentAsString(StandardCharsets.UTF_8));
    }
}
