package pl.kiedydojade.adapter.web;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.support.RequestContextUtils;

/** Serves the built pages ({@code frontend/*.html}, packed into the jar under {@code static/}). */
public final class Pages {
    private static final MediaType HTML = new MediaType("text", "html", StandardCharsets.UTF_8);

    private Pages() {}

    /**
     * {@code name}: the page's file, e.g. {@code "schedule.html"}. {@code __ORIGIN__} in it (in the canonical address)
     * becomes the site's {@link PublicUrl}.
     */
    public static ResponseEntity<Resource> html(String name) {
        return ResponseEntity.ok().contentType(HTML).body(withOrigin(new ClassPathResource("static/" + name)));
    }

    private static Resource withOrigin(Resource page) {
        if (!page.exists()) {
            return page;
        }
        var request = ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()).getRequest();
        try (InputStream in = page.getInputStream()) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            String url = RequestContextUtils.findWebApplicationContext(request).getEnvironment()
                    .getProperty(PublicUrl.PROPERTY, PublicUrl.LOCAL);
            return new ByteArrayResource(text.replace("__ORIGIN__", url).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
