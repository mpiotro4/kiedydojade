package pl.kiedydojade.adapter.web.seo;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import pl.kiedydojade.core.config.KiedyProperties;

@WebMvcTest(value = SeoController.class, properties = "kiedy.public-url=https://example.pl")
@EnableConfigurationProperties(KiedyProperties.class)
class SeoControllerTest {
    @Autowired
    MockMvc mvc;

    @Test
    void robotsPointsToTheSitemap() throws Exception {
        mvc.perform(get("/robots.txt"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Sitemap: https://example.pl/sitemap.xml")));
    }

    @Test
    void theIconIsAlsoWhereBrowsersLookByThemselves() throws Exception {
        mvc.perform(get("/favicon.ico"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG));
    }

    @Test
    void sitemapListsThePublicPagesAtTheConfiguredAddressWhateverTheHostHeaderSays() throws Exception {
        mvc.perform(get("/sitemap.xml").header("Host", "other.example"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<loc>https://example.pl/rozklad</loc>")));
    }
}
