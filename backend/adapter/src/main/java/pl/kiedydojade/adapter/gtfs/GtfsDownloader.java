package pl.kiedydojade.adapter.gtfs;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import pl.kiedydojade.domain.enums.GtfsFile;

/**
 * Downloads the GTFS zip and replaces the unpacked directory with it. Only the files the loader reads are
 * unpacked, and only under their own names (nothing in the archive can choose where it is written). The new
 * feed is built next to the target and checked first, so a failed or broken download leaves the old one in use.
 */
public final class GtfsDownloader {
    private static final Logger log = LoggerFactory.getLogger(GtfsDownloader.class);

    /** Without these the feed is useless; an archive missing one is rejected. */
    static final List<String> REQUIRED = Stream.of(GtfsFile.TRIPS, GtfsFile.STOP_TIMES, GtfsFile.STOPS,
            GtfsFile.SHAPES, GtfsFile.CALENDAR_DATES).map(GtfsFile::fileName).toList();
    private static final Set<String> UNPACKED = Stream.of(GtfsFile.values()).map(GtfsFile::fileName)
            .collect(Collectors.toUnmodifiableSet());

    private final String url;
    private final Path target;
    private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(30)).build();

    public GtfsDownloader(String url, Path target) {
        this.url = url;
        this.target = target.toAbsolutePath().normalize();
    }

    /** The directory the feed is unpacked into. */
    public Path target() {
        return target;
    }

    /**
     * Whether the unpacked feed has no {@code frequencies.txt}, the only thing that says when the metro runs: a version of
     * the app that did not read it yet left it out.
     */
    public boolean lacksFrequencies() {
        return !Files.exists(target.resolve(GtfsFile.FREQUENCIES.fileName()));
    }

    /** Downloads and swaps in a fresh feed. Throws, leaving the current one untouched, if anything goes wrong. */
    public synchronized void refresh() throws IOException {
        Path parent = target.getParent();
        Files.createDirectories(parent);
        Path zip = Files.createTempFile(parent, "gtfs-", ".zip");
        Path staging = sibling(".new");
        Path old = sibling(".old");
        try {
            log.info("Downloading GTFS from {}", url);
            long t0 = System.nanoTime();
            download(zip);
            log.info("GTFS downloaded: {} KB in {} ms", Files.size(zip) / 1024, (System.nanoTime() - t0) / 1_000_000);
            deleteTree(staging);
            Files.createDirectory(staging);
            unpack(zip, staging);
            validate(staging);
            log.info("GTFS unpacked and validated");
            deleteTree(old);
            if (Files.exists(target)) {
                Files.move(target, old, StandardCopyOption.ATOMIC_MOVE);
            }
            Files.move(staging, target, StandardCopyOption.ATOMIC_MOVE);
            deleteTree(old);
            log.info("GTFS feed replaced in {}", target);
        } catch (IOException | RuntimeException e) {
            deleteTree(staging);
            if (!Files.exists(target) && Files.exists(old)) {   // the swap failed half way: put the old feed back
                Files.move(old, target, StandardCopyOption.ATOMIC_MOVE);
            }
            throw e;
        } finally {
            Files.deleteIfExists(zip);
        }
    }

    private Path sibling(String suffix) {
        return target.resolveSibling(target.getFileName() + suffix);
    }

    private void download(Path to) throws IOException {
        try {
            HttpResponse<Path> r = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(15))
                    .GET().build(), HttpResponse.BodyHandlers.ofFile(to));
            if (r.statusCode() != 200) {
                throw new IOException("GTFS download failed: HTTP " + r.statusCode() + " from " + url);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("GTFS download interrupted", e);
        }
    }

    private static void unpack(Path zip, Path into) throws IOException {
        try (ZipFile zf = new ZipFile(zip.toFile())) {
            for (var en = zf.entries(); en.hasMoreElements();) {
                ZipEntry entry = en.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                String name = Path.of(entry.getName()).getFileName().toString();   // flat, never a path from the archive
                if (!UNPACKED.contains(name)) {
                    continue;
                }
                Path file = into.resolve(name).normalize();
                if (!file.startsWith(into)) {   // cannot happen with the names above; keeps that true if they change
                    throw new IOException("GTFS archive entry leaves the target directory: " + entry.getName());
                }
                try (InputStream in = zf.getInputStream(entry)) {
                    Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private static void validate(Path dir) throws IOException {
        for (String f : REQUIRED) {
            Path p = dir.resolve(f);
            if (!Files.isRegularFile(p) || Files.size(p) == 0) {
                throw new IOException("GTFS archive has no usable " + f);
            }
        }
    }

    private static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : (Iterable<Path>) walk.sorted(Comparator.reverseOrder())::iterator) {
                Files.delete(p);
            }
        }
    }
}
