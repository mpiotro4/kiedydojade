package pl.kiedydojade.adapter.cityapi.parking;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import pl.kiedydojade.adapter.cityapi.ApiError;
import pl.kiedydojade.domain.parking.ParkingSpot;
import tools.jackson.databind.JsonNode;

/**
 * Parsing of the city's parking dataset (dbstore_get). The city returns {"result":[{"values":[{"key":..,"value":..}]}]}
 * (or plain objects); field names differ between datasets, so columns are recognised by words in the key
 * ("wolne", "liczba miejsc", "nazwa", "szerokosc"...) rather than by one fixed spelling.
 */
final class ParkingPayloads {
    private ParkingPayloads() {}

    private static final Pattern FREE = Pattern.compile("woln|free|dostepn|available|vacan");
    private static final Pattern CAPACITY = Pattern.compile("pojemnosc|capacity|ogolem|total|calkowit|liczba_miejsc|ilosc_miejsc|miejsc_ogolem|^miejsca$|^liczba_miejsc_parkingowych$");
    private static final Pattern NAME = Pattern.compile("nazwa|name|parking|lokalizacja|adres|address|ulica");
    private static final Pattern ID = Pattern.compile("^id$|_id$|^id_|identyfikator|kod|symbol|numer");
    private static final Pattern LAT = Pattern.compile("^lat|szerokosc|latitude|wsp_y|^y$");
    private static final Pattern LON = Pattern.compile("^lon|^lng|dlugosc|longitude|wsp_x|^x$");

    static List<ParkingSpot> parse(JsonNode payload) {
        JsonNode parkings = null;
        for (String key : new String[] {"carParks", "Parkings"}) {
            if (payload.path(key).isArray()) {
                parkings = payload.get(key);
            } else if (payload.path("result").path(key).isArray()) {
                parkings = payload.get("result").get(key);
            }
            if (parkings != null) {
                break;
            }
        }
        return parkings != null ? parseParkings(parkings) : parseGeneric(payload);
    }

    /**
     * The get_m_parkingi_wolne_miejsca layout: {"Parkings":[{"name","latitude","longitude","total_places":[{"level",
     * "standard",...}],"free_places_total":{"public",...}}]}. Free = the public count; capacity = standard places on all levels.
     * The feed has no id, so the name is the id.
     */
    static List<ParkingSpot> parseParkings(JsonNode parkings) {
        List<ParkingSpot> out = new ArrayList<>();
        for (JsonNode p : parkings) {
            String name = p.path("name").asString("").strip();
            JsonNode free = p.path("free_places_total").path("public");
            if (name.isEmpty() || free.isMissingNode() || free.isNull()) {
                continue;
            }
            Integer capacity = null;
            if (p.path("total_places").isArray()) {
                int sum = 0;
                for (JsonNode level : p.get("total_places")) {
                    Double d = number(level.path("standard").asString("0"));
                    sum += d == null ? 0 : (int) Math.round(d);
                }
                capacity = sum > 0 ? sum : null;
            }
            Double fr = number(free.asString(""));
            if (fr == null) {
                continue;
            }
            out.add(new ParkingSpot(name, name, capacity, number(p.path("latitude").asString("")),
                    number(p.path("longitude").asString("")), Math.max(0, (int) Math.round(fr))));
        }
        return out;
    }

    static List<ParkingSpot> parseGeneric(JsonNode payload) {
        JsonNode rows = payload.isObject() ? payload.get("result") : payload;
        if (rows == null || rows.isString()) {
            throw new ApiError("Parking API: " + (rows == null ? "no result in the response" : rows.asString()));
        }
        if (!rows.isArray()) {
            throw new ApiError("Parking API: unexpected response shape");
        }
        List<ParkingSpot> out = new ArrayList<>();
        int n = 0;
        for (JsonNode row : rows) {
            n++;
            ParkingSpot spot = parseRow(flatten(row), n);
            if (spot != null) {
                out.add(spot);
            }
        }
        return out;
    }

    /** Every key (normalised) with its text value, whichever of the two layouts the row has. */
    static Map<String, String> flatten(JsonNode row) {
        Map<String, String> m = new LinkedHashMap<>();
        JsonNode values = row.get("values");
        if (values != null && values.isArray()) {
            for (JsonNode kv : values) {
                put(m, kv.path("key").asString(""), kv.get("value"));
            }
        } else if (row.isObject()) {
            row.properties().forEach(e -> put(m, e.getKey(), e.getValue()));
        }
        return m;
    }

    private static void put(Map<String, String> m, String key, JsonNode value) {
        if (!key.isBlank() && value != null && value.isValueNode() && !value.isNull()) {
            m.put(norm(key), value.asString("").strip());
        }
    }

    static String norm(String s) {
        String d = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").replace('ł', 'l').replace('Ł', 'L');
        return d.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_|_$", "");
    }

    static ParkingSpot parseRow(Map<String, String> f, int index) {
        Integer free = firstInt(f, FREE, null);
        if (free == null) {
            return null;                       // no count: nothing to chart
        }
        String name = first(f, NAME, FREE);
        if (name == null) {
            name = "Parking " + index;
        }
        String id = first(f, ID, FREE);
        Integer capacity = firstInt(f, CAPACITY, FREE);
        Double lat = firstDouble(f, LAT);
        Double lon = firstDouble(f, LON);
        return new ParkingSpot(id != null ? id : name, name, capacity, lat, lon, Math.max(0, free));
    }

    private static String first(Map<String, String> f, Pattern p, Pattern exclude) {
        for (var e : f.entrySet()) {
            if (p.matcher(e.getKey()).find() && !(exclude != null && exclude.matcher(e.getKey()).find())
                    && !e.getValue().isBlank()) {
                return e.getValue();
            }
        }
        return null;
    }

    private static Integer firstInt(Map<String, String> f, Pattern p, Pattern exclude) {
        for (var e : f.entrySet()) {
            if (p.matcher(e.getKey()).find() && !(exclude != null && exclude.matcher(e.getKey()).find())) {
                Double d = number(e.getValue());
                if (d != null) {
                    return (int) Math.round(d);
                }
            }
        }
        return null;
    }

    private static Double firstDouble(Map<String, String> f, Pattern p) {
        for (var e : f.entrySet()) {
            if (p.matcher(e.getKey()).find()) {
                Double d = number(e.getValue());
                if (d != null) {
                    return d;
                }
            }
        }
        return null;
    }

    private static Double number(String s) {
        try {
            return Double.parseDouble(s.replace(',', '.').replaceAll("[^0-9.\\-]", ""));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
