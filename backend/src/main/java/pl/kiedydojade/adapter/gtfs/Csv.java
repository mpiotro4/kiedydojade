package pl.kiedydojade.adapter.gtfs;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Minimal CSV reading for GTFS files: header row, one record per line, quotes allowed within a line. */
final class Csv {
    /** One record with access by column name. Missing columns read as the default. */
    record Row(Map<String, Integer> columns, List<String> values) {
        String get(String column) {
            return get(column, "");
        }

        String get(String column, String dflt) {
            Integer i = columns.get(column);
            return i == null || i >= values.size() ? dflt : values.get(i);
        }
    }

    private Csv() {}

    /**
     * Streams the file, parsing only lines for which {@code wanted} holds on the text before the first comma
     * (the first column), so the huge stop_times file is skipped cheaply.
     */
    static void read(Path file, Predicate<String> wanted, Consumer<Row> onRow) {
        try (BufferedReader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String header = in.readLine();
            if (header == null) {
                return;
            }
            if (header.startsWith("﻿")) {
                header = header.substring(1);
            }
            Map<String, Integer> columns = new HashMap<>();
            List<String> names = split(header.strip());
            for (int i = 0; i < names.size(); i++) {
                columns.put(names.get(i), i);
            }
            String line;
            while ((line = in.readLine()) != null) {
                if (line.isEmpty()) {
                    continue;
                }
                int comma = line.indexOf(',');
                String first = comma < 0 ? line : line.substring(0, comma);
                if (wanted != null && !wanted.test(first.startsWith("\"") ? split(line).getFirst() : first)) {
                    continue;
                }
                onRow.accept(new Row(columns, split(line)));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file, e);
        }
    }

    static void read(Path file, Consumer<Row> onRow) {
        read(file, null, onRow);
    }

    static List<String> split(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        cur.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    cur.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                out.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        out.add(cur.toString());
        return out;
    }
}
