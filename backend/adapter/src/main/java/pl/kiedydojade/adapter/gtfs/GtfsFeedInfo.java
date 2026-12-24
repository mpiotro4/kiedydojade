package pl.kiedydojade.adapter.gtfs;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import pl.kiedydojade.core.sources.port.TimetableFeed;
import pl.kiedydojade.domain.enums.GtfsFile;

/** The version of the unpacked feed: feed_info.txt and the time the files were written. */
public final class GtfsFeedInfo implements TimetableFeed {
    private final Path dir;

    public GtfsFeedInfo(Path dir) {
        this.dir = dir;
    }

    @Override
    public Optional<Version> version() {
        Path trips = dir.resolve(GtfsFile.TRIPS.fileName());
        if (!Files.isRegularFile(trips)) {
            return Optional.empty();
        }
        try {
            var madeAt = new AtomicReference<String>();
            Path info = dir.resolve(GtfsFile.FEED_INFO.fileName());
            if (Files.isRegularFile(info)) {
                Csv.read(info, row -> madeAt.set(row.get("feed_version")));
            }
            return Optional.of(new Version(madeAt.get(), Files.getLastModifiedTime(trips).toInstant()));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read the feed in " + dir, e);
        }
    }
}
