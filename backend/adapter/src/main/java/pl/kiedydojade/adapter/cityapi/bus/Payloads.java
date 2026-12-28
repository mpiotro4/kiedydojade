package pl.kiedydojade.adapter.cityapi.bus;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import pl.kiedydojade.adapter.cityapi.ApiError;
import pl.kiedydojade.domain.enums.TimeFormat;
import pl.kiedydojade.domain.bus.Lines;
import tools.jackson.databind.JsonNode;
import pl.kiedydojade.domain.bus.Reading;
import pl.kiedydojade.domain.bus.RtVehicle;
import pl.kiedydojade.domain.time.Times;

/** Parsing of the two JSON payloads we read: ZTM vehicle positions and the mkuran.pl GTFS-RT vehicles. */
final class Payloads {
    private static final DateTimeFormatter API_TIME = TimeFormat.DATE_TIME.formatter();

    private Payloads() {}

    /**
     * '2026-12-06 12:16:43' (local Warsaw time) to an instant. During the autumn DST change one local hour
     * happens twice; the API gives no offset, so the first occurrence is taken.
     */
    static Instant parseApiTime(String s) {
        return LocalDateTime.parse(s.strip(), API_TIME).atZone(Times.LOCAL).toInstant();
    }

    /**
     * Accepts the bare list the API returns today, or the documented {"result": [...]}. A "result" that is a
     * string is an error message from the API. Records of other lines and malformed records are skipped.
     */
    static List<Reading> parsePositions(JsonNode payload, Set<String> lines) {
        JsonNode rows = payload;
        if (payload.isObject()) {
            rows = payload.get("result");
            if (rows == null || !rows.isArray()) {
                String what = rows != null ? rows.asString() : payload.toString();
                throw new ApiError(("API error: " + what).substring(0, Math.min(300, ("API error: " + what).length())));
            }
        }
        if (!rows.isArray()) {
            throw new ApiError("Unexpected payload type " + rows.getNodeType());
        }
        List<Reading> out = new ArrayList<>();
        for (JsonNode r : rows) {
            try {
                String line = text(r, "Lines");
                if (lines != null && !lines.isEmpty() && !lines.contains(line)) {
                    continue;
                }
                out.add(new Reading(vehicleId(line, text(r, "VehicleNumber")), line, text(r, "Brigade"), parseApiTime(text(r, "Time")),
                        number(r, "Lat"), number(r, "Lon")));
            } catch (RuntimeException e) {
                // malformed record: skipped
            }
        }
        return out;
    }

    /** GTFS-RT JSON from mkuran.pl to {side number (= ZTM VehicleNumber): RtVehicle}. */
    static Map<String, RtVehicle> parseRt(JsonNode payload) {
        Map<String, RtVehicle> out = new HashMap<>();
        for (JsonNode p : payload.path("positions")) {
            String side = p.path("side_number").asString("");
            String tripId = p.path("trip_id").asString("");
            if (!side.isEmpty() && !tripId.isEmpty()) {
                out.put(vehicleId(tripLine(tripId), side), new RtVehicle(tripId, OffsetDateTime.parse(p.get("timestamp").asString()).toInstant()));
            }
        }
        return out;
    }

    /**
     * Trams and buses are numbered separately and the same number is in use by both, so a tram's number gets a T:
     * the vehicle id has to be unique (trackers, the positions table, /api/vehicle).
     */
    static String vehicleId(String line, String number) {
        return Lines.isTram(line) ? "T" + number : number;
    }

    /** The line in an mkuran.pl trip id, e.g. {@code 2026-12-28:9:PcS:26:1008}; empty if it is not shaped like that. */
    private static String tripLine(String tripId) {
        String[] parts = tripId.split(":");
        return parts.length > 1 ? parts[1] : "";
    }

    private static String text(JsonNode r, String field) {
        JsonNode n = r.get(field);
        if (n == null || n.isNull()) {
            throw new IllegalArgumentException("missing " + field);
        }
        return n.asString().strip();
    }

    private static double number(JsonNode r, String field) {
        JsonNode n = r.get(field);
        if (n == null || n.isNull()) {
            throw new IllegalArgumentException("missing " + field);
        }
        return n.isNumber() ? n.doubleValue() : Double.parseDouble(n.asString().strip());
    }
}
