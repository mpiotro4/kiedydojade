package pl.kiedydojade.support;

import java.nio.file.Files;
import java.nio.file.Path;

/** Finds the monorepo's testdata/ directory from wherever the tests run. */
public final class TestData {
    private TestData() {}

    public static Path dir() {
        Path p = Path.of("").toAbsolutePath();
        while (p != null && !Files.isDirectory(p.resolve("testdata"))) {
            p = p.getParent();
        }
        if (p == null) {
            throw new IllegalStateException("testdata/ not found above " + Path.of("").toAbsolutePath());
        }
        return p.resolve("testdata");
    }

    public static Path gtfs() {
        return dir().resolve("gtfs/134_2026-12-06");
    }

    public static Path replay(String name) {
        return dir().resolve("replay").resolve(name);
    }
}
