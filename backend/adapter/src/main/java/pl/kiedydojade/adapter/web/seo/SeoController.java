package pl.kiedydojade.adapter.web.seo;

import java.util.List;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import pl.kiedydojade.adapter.web.PublicUrl;

/** What crawlers ask for first: {@code /robots.txt} and the list of the public pages. */
@RestController
public class SeoController {
    /** The pages for search results: those open in deploy/Caddyfile, without /autobus (noindex, see vite.config.ts). */
    private static final List<String> PAGES = List.of("/", "/planer", "/rozklad", "/heatmapa", "/o-projekcie");

    private final String url;

    public SeoController(@Value("${" + PublicUrl.PROPERTY + ":" + PublicUrl.LOCAL + "}") String url) {
        this.url = url;
    }

    @GetMapping(value = "/robots.txt", produces = "text/plain;charset=UTF-8")
    public String robots() {
        // /api/ stays open: a crawler that runs scripts needs it to show the pages. The built HTML files under
        // /static/ are copies of the pages, so only their real addresses should be indexed.
        return """
                User-agent: *
                Disallow: /static/*.html
                Sitemap: %s/sitemap.xml
                """.formatted(url);
    }

    /**
     * Browsers ask for this address on their own when a response names no icon, such as an API answer opened in a tab.
     * The pages link the same picture as {@code /static/favicon.png}.
     */
    @GetMapping("/favicon.ico")
    public ResponseEntity<Resource> favicon() {
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).body(new ClassPathResource("static/favicon.png"));
    }

    @GetMapping(value = "/sitemap.xml", produces = "application/xml;charset=UTF-8")
    public String sitemap() {
        return PAGES.stream()
                .map(page -> "  <url><loc>" + url + page + "</loc></url>\n")
                .collect(Collectors.joining("", """
                        <?xml version="1.0" encoding="UTF-8"?>
                        <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                        """, "</urlset>\n"));
    }
}
