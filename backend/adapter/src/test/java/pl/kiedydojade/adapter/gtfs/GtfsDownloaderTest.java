package pl.kiedydojade.adapter.gtfs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The nightly feed swap, against a local HTTP server: a good archive replaces the feed, a bad one changes nothing. */
class GtfsDownloaderTest {
    @TempDir
    Path tmp;
    HttpServer server;
    volatile int status = 200;
    volatile byte[] body;
    Path target;
    GtfsDownloader downloader;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/gtfs.zip", ex -> {
            byte[] b = body == null ? new byte[0] : body;
            ex.sendResponseHeaders(status, status == 200 ? b.length : -1);
            if (status == 200) {
                ex.getResponseBody().write(b);
            }
            ex.close();
        });
        server.start();
        target = tmp.resolve("data").resolve("gtfs");
        downloader = new GtfsDownloader("http://127.0.0.1:" + server.getAddress().getPort() + "/gtfs.zip", target);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private static byte[] zip(Map<String, String> files) throws IOException {
        var out = new ByteArrayOutputStream();
        try (var z = new ZipOutputStream(out)) {
            for (var e : files.entrySet()) {
                z.putNextEntry(new ZipEntry(e.getKey()));
                z.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static Map<String, String> feed(String marker) {
        var m = new LinkedHashMap<String, String>();
        for (String f : GtfsDownloader.REQUIRED) {
            m.put(f, "col\n" + marker + "\n");
        }
        m.put("agency.txt", "not needed\n");
        return m;
    }

    private void existingFeed(String marker) throws IOException {
        Files.createDirectories(target);
        Files.writeString(target.resolve("trips.txt"), marker);
    }

    @Test
    void replacesTheFeedAndUnpacksOnlyWhatTheLoaderReads() throws IOException {
        existingFeed("old");
        body = zip(feed("new"));

        downloader.refresh();

        assertThat(Files.readString(target.resolve("trips.txt"))).contains("new");
        assertThat(target.resolve("agency.txt")).doesNotExist();
        try (Stream<Path> left = Files.list(target.getParent())) {            // no .new, .old or temp zip left behind
            assertThat(left.map(p -> p.getFileName().toString())).containsExactly("gtfs");
        }
    }

    @Test
    void knowsAFeedUnpackedWithoutTheMetrosFrequencies() throws IOException {
        existingFeed("old");
        assertThat(downloader.lacksFrequencies()).isTrue();
        var feed = feed("new");
        feed.put("frequencies.txt", "trip_id\n");
        body = zip(feed);

        downloader.refresh();

        assertThat(downloader.lacksFrequencies()).isFalse();
    }

    @Test
    void worksWhenThereIsNoFeedYet() throws IOException {
        body = zip(feed("first"));

        downloader.refresh();

        assertThat(Files.readString(target.resolve("stop_times.txt"))).contains("first");
    }

    @Test
    void keepsTheOldFeedWhenTheArchiveIsMissingAFile() throws IOException {
        existingFeed("old");
        var broken = feed("new");
        broken.remove("stop_times.txt");
        body = zip(broken);

        assertThatThrownBy(downloader::refresh).hasMessageContaining("stop_times.txt");

        assertThat(Files.readString(target.resolve("trips.txt"))).isEqualTo("old");
        try (Stream<Path> left = Files.list(target.getParent())) {
            assertThat(left.map(p -> p.getFileName().toString())).containsExactly("gtfs");
        }
    }

    @Test
    void keepsTheOldFeedOnAnHttpError() throws IOException {
        existingFeed("old");
        status = 500;

        assertThatThrownBy(downloader::refresh).hasMessageContaining("HTTP 500");

        assertThat(Files.readString(target.resolve("trips.txt"))).isEqualTo("old");
    }

    @Test
    void keepsTheOldFeedWhenTheDownloadIsNotAZip() throws IOException {
        existingFeed("old");
        body = "<html>maintenance</html>".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(downloader::refresh).isInstanceOf(IOException.class);

        assertThat(Files.readString(target.resolve("trips.txt"))).isEqualTo("old");
    }

    @Test
    void ignoresEntryPathsInTheArchive() throws IOException {
        var m = feed("new");
        m.put("../../evil.txt", "x");
        m.put("sub/dir/routes.txt", "route_id\n134\n");
        body = zip(m);

        downloader.refresh();

        assertThat(tmp.resolve("evil.txt")).doesNotExist();
        assertThat(Files.readString(target.resolve("routes.txt"))).contains("134");
    }
}
