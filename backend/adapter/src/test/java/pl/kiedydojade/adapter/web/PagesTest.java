package pl.kiedydojade.adapter.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockServletContext;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.context.support.GenericWebApplicationContext;
import org.springframework.web.servlet.DispatcherServlet;

class PagesTest {
    @AfterEach
    void forgetTheRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void theCanonicalAddressIsTheConfiguredOne() throws IOException {
        var context = new GenericWebApplicationContext(new MockServletContext());
        context.setEnvironment(new MockEnvironment().withProperty(PublicUrl.PROPERTY, "https://example.pl"));
        var request = new MockHttpServletRequest();
        request.setAttribute(DispatcherServlet.WEB_APPLICATION_CONTEXT_ATTRIBUTE, context);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        var page = Pages.html("probe-page.html").getBody();

        assertEquals("<link rel=\"canonical\" href=\"https://example.pl/\">\n",
                page.getContentAsString(StandardCharsets.UTF_8));
    }
}
