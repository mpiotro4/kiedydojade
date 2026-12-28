package pl.kiedydojade.adapter.cityapi.bus;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;

class LivePositionSourceTest {
    @Test
    void anErrorIsDescribedInOneShortLine() {
        var page = "<html>\n<h1>Serwis chwilowo niedostępny</h1></html>".getBytes(StandardCharsets.UTF_8);
        var notFound = HttpClientErrorException.create(HttpStatus.NOT_FOUND, "Not Found", new HttpHeaders(), page,
                StandardCharsets.UTF_8);
        assertThat(LivePositionSource.describe(notFound)).isEqualTo("HTTP 404");
        assertThat(LivePositionSource.describe(new IllegalStateException("a\n" + "b".repeat(500))))
                .hasSize(201).doesNotContain("\n");
    }
}
