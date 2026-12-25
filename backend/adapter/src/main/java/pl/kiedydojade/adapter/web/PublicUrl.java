package pl.kiedydojade.adapter.web;

/**
 * The address the site is public at, e.g. {@code https://example.pl}, without a slash at the end: what canonical
 * links and the sitemap say. Configured, not read from the request, so a forged Host header cannot get into a page.
 */
public final class PublicUrl {
    public static final String PROPERTY = "kiedy.public-url";
    public static final String LOCAL = "http://localhost:8134";

    private PublicUrl() {}
}
