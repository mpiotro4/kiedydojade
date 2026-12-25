package pl.kiedydojade.adapter.web;

import jakarta.servlet.http.HttpServletRequest;
import java.util.regex.Pattern;

/**
 * The address the site was asked for, e.g. {@code https://example.pl}: the domain is configured only in Caddy, which
 * passes the Host header on and says in X-Forwarded-Proto that the client used https.
 */
public final class Origin {
    /** A name or address with an optional port: the header ends up inside HTML and XML. */
    private static final Pattern HOST = Pattern.compile("[A-Za-z0-9.-]+(:[0-9]+)?|\\[[0-9a-fA-F:.]+](:[0-9]+)?");

    private Origin() {}

    public static String of(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-Proto");
        String scheme = "https".equals(forwarded) || "http".equals(forwarded) ? forwarded : request.getScheme();
        String host = request.getHeader("Host");
        return scheme + "://" + (host != null && HOST.matcher(host).matches() ? host : "localhost");
    }
}
