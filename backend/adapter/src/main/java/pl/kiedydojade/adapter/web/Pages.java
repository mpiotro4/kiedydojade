package pl.kiedydojade.adapter.web;

import java.nio.charset.StandardCharsets;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Serves the built pages ({@code frontend/*.html}, packed into the jar under {@code static/}). */
public final class Pages {
    private static final MediaType HTML = new MediaType("text", "html", StandardCharsets.UTF_8);

    private Pages() {}

    /** {@code name}: the page's file, e.g. {@code "schedule.html"}. */
    public static ResponseEntity<Resource> html(String name) {
        return ResponseEntity.ok().contentType(HTML).body(new ClassPathResource("static/" + name));
    }
}
