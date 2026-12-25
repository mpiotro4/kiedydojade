package pl.kiedydojade.adapter.web.seo;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.web.servlet.MockMvc;
import pl.kiedydojade.core.config.KiedyProperties;

@WebMvcTest(SeoController.class)
@EnableConfigurationProperties(KiedyProperties.class)
class SeoControllerTest {
    @Autowired
    MockMvc mvc;

    @Test
    void robotsPointsToTheSitemapOfTheAskedSite() throws Exception {
        mvc.perform(get("/robots.txt").header("Host", "example.pl").header("X-Forwarded-Proto", "https"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Sitemap: https://example.pl/sitemap.xml")));
    }

    @Test
    void sitemapListsThePublicPages() throws Exception {
        mvc.perform(get("/sitemap.xml").header("Host", "example.pl").header("X-Forwarded-Proto", "https"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<loc>https://example.pl/rozklad</loc>")));
    }

    @Test
    void aStrangeHostIsNotRepeated() throws Exception {
        mvc.perform(get("/sitemap.xml").header("Host", "a<b>"))
                .andExpect(content().string(containsString("<loc>http://localhost/</loc>")));
    }
}
