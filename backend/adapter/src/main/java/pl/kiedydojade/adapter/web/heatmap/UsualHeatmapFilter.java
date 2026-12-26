package pl.kiedydojade.adapter.web.heatmap;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Objects;
import java.util.zip.GZIPOutputStream;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;
import pl.kiedydojade.core.heatmap.service.HeatmapJson;
import pl.kiedydojade.core.heatmap.service.HeatmapService;
import pl.kiedydojade.domain.heatmap.HeatFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Answers the heatmap's opening view from memory, written and compressed once, before {@code HeavyRequestLimit} counts
 * it: it costs next to nothing, so many visitors arriving at once are not refused. Any other request, and this one
 * while the view is not in memory, goes on to the controller and counts as a heavy one.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)   // after PathParametersFilter
class UsualHeatmapFilter extends OncePerRequestFilter {
    private final ObjectProvider<HeatmapService> heatmap;   // absent in the tests of other controllers
    private final JsonMapper json;
    private Written written;

    UsualHeatmapFilter(ObjectProvider<HeatmapService> heatmap, JsonMapper json) {
        this.heatmap = heatmap;
        this.json = json;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getMethod().equals("GET")
                || !UrlPathHelper.defaultInstance.getPathWithinApplication(request).equals("/api/segments/heat");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        HeatmapService service = heatmap.getIfAvailable();
        HeatFilter usual = service == null ? null : service.usual();
        HeatmapJson.Heat ready = usual != null && asksFor(request, usual) ? service.ready(usual).orElse(null) : null;
        if (ready == null) {
            chain.doFilter(request, response);
            return;
        }
        Written w = written(ready);
        String accepted = request.getHeader(HttpHeaders.ACCEPT_ENCODING);
        boolean gzip = accepted != null && accepted.contains("gzip");
        byte[] body = gzip ? w.gzip() : w.plain();
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setHeader(HttpHeaders.CACHE_CONTROL, HeatmapController.HEAT_CACHE);
        response.setHeader(HttpHeaders.VARY, HttpHeaders.ACCEPT_ENCODING);
        if (gzip) {
            response.setHeader(HttpHeaders.CONTENT_ENCODING, "gzip");   // Caddy leaves an encoded answer as it is
        }
        response.setContentLength(body.length);
        response.getOutputStream().write(body);
    }

    /** Whether the parameters mean this filter, with the controller's defaults for those left out. */
    private static boolean asksFor(HttpServletRequest q, HeatFilter usual) {
        return is(q, "from", usual.from().toString())
                && is(q, "to", usual.to().minusDays(1).toString())
                && is(q, "days", usual.dayGroup())
                && is(q, "slot_from", String.valueOf(usual.slotFrom()))
                && is(q, "slot_to", String.valueOf(usual.slotTo()))
                && Objects.requireNonNullElse(q.getParameter("line"), "").isEmpty();
    }

    private static boolean is(HttpServletRequest request, String name, String usual) {
        String value = request.getParameter(name);
        return value == null || value.equals(usual);
    }

    private synchronized Written written(HeatmapJson.Heat heat) throws IOException {
        if (written == null || written.of() != heat) {
            byte[] plain = json.writeValueAsBytes(heat);
            var out = new ByteArrayOutputStream();
            try (var gzip = new GZIPOutputStream(out)) {
                gzip.write(plain);
            }
            written = new Written(heat, plain, out.toByteArray());
        }
        return written;
    }

    private record Written(HeatmapJson.Heat of, byte[] plain, byte[] gzip) {}
}
