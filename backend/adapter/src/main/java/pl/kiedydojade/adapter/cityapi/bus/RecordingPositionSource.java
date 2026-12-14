package pl.kiedydojade.adapter.cityapi.bus;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import pl.kiedydojade.adapter.cityapi.ApiJson;
import pl.kiedydojade.domain.bus.Poll;
import pl.kiedydojade.domain.bus.Reading;
import pl.kiedydojade.domain.bus.RtVehicle;
import pl.kiedydojade.core.bus.port.PositionSource;
import tools.jackson.databind.JsonNode;

/**
 * Recorded city API responses: pairs {@code api_HHMMSS.json} / {@code rt_HHMMSS.json} in one directory, read in
 * name order. The newest GPS time stands in for the fetch time. Unreadable or empty API files are skipped.
 */
public final class RecordingPositionSource implements PositionSource {
    private static final Logger log = LoggerFactory.getLogger(RecordingPositionSource.class);

    private final Iterator<Path> files;
    private final Set<String> lines;
    private Poll next;

    public RecordingPositionSource(Path dir, Set<String> lines) {
        try (Stream<Path> s = Files.list(dir)) {
            this.files = s.filter(p -> p.getFileName().toString().matches("api_.*\\.json"))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString())).toList().iterator();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        this.lines = lines;
    }

    public boolean hasNext() {
        while (next == null && files.hasNext()) {
            next = read(files.next());
        }
        return next != null;
    }

    /** The next recorded poll; throws when the recording is over. */
    @Override
    public Poll fetch() {
        if (!hasNext()) {
            throw new NoSuchElementException("end of recording");
        }
        Poll p = next;
        next = null;
        return p;
    }

    private Poll read(Path apiFile) {
        List<Reading> readings;
        try {
            readings = Payloads.parsePositions(ApiJson.MAPPER.readTree(Files.readString(apiFile)), lines);
        } catch (Exception e) {
            log.warn("{}: {}", apiFile.getFileName(), e.toString());
            return null;
        }
        if (readings.isEmpty()) {
            return null;
        }
        Path rtFile = apiFile.resolveSibling(apiFile.getFileName().toString().replaceFirst("api_", "rt_"));
        Map<String, RtVehicle> rt = Map.of();
        try {
            if (Files.exists(rtFile)) {
                JsonNode payload = ApiJson.MAPPER.readTree(Files.readString(rtFile));
                rt = Payloads.parseRt(payload);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return new Poll(readings, rt, readings.stream().map(Reading::time).max(Comparator.naturalOrder()).orElseThrow());
    }
}
