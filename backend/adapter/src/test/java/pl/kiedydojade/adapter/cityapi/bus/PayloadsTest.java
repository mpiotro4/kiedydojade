package pl.kiedydojade.adapter.cityapi.bus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.Test;
import pl.kiedydojade.adapter.cityapi.ApiError;
import pl.kiedydojade.adapter.cityapi.ApiJson;
import pl.kiedydojade.support.TestData;
import tools.jackson.databind.JsonNode;

class PayloadsTest {
    private static JsonNode file(String name) throws Exception {
        return ApiJson.MAPPER.readTree(Files.readString(TestData.dir().resolve("api").resolve(name)));
    }

    private static JsonNode json(String s) {
        return ApiJson.MAPPER.readTree(s);
    }

    @Test
    void apiTimeIsLocalWarsaw() {
        assertThat(Payloads.parseApiTime("2026-12-06 12:00:00")).isEqualTo(Instant.parse("2026-12-06T11:00:00Z"));   // CET
        assertThat(Payloads.parseApiTime("2026-07-01 12:00:00")).isEqualTo(Instant.parse("2026-07-01T10:00:00Z"));   // CEST
    }

    @Test
    void repeatedHourInAutumnTakesTheFirstOccurrence() {
        // 2026-10-25 02:30 happens twice in Warsaw; the first one is still summer time (UTC+2)
        assertThat(Payloads.parseApiTime("2026-10-25 02:30:00")).isEqualTo(Instant.parse("2026-10-25T00:30:00Z"));
    }

    @Test
    void bareListIsParsedAndFilteredByLine() throws Exception {
        JsonNode payload = file("api_positions_full.json");
        var all = Payloads.parsePositions(payload, null);
        var only = Payloads.parsePositions(payload, Set.of("134"));
        assertThat(all.size()).isGreaterThan(100);
        assertThat(only).isNotEmpty().allMatch(r -> r.line().equals("134"));
    }

    @Test
    void documentedResultWrapperIsAccepted() {
        var rows = json("""
                {"result": [{"Lines": "134", "Brigade": "1", "VehicleNumber": "1918", "Lat": 52.27, "Lon": 20.97,
                             "Time": "2026-12-06 12:00:00"}]}""");
        assertThat(Payloads.parsePositions(rows, null)).hasSize(1);
    }

    @Test
    void resultAsTextIsAnError() {
        assertThatThrownBy(() -> Payloads.parsePositions(json("{\"result\": \"Błędna metoda lub parametry wywołania\"}"), null))
                .isInstanceOf(ApiError.class).hasMessageContaining("Błędna metoda");
    }

    @Test
    void recorded403BodyIsAnError() throws Exception {
        assertThatThrownBy(() -> Payloads.parsePositions(file("api_error_bad_token.json"), null))
                .isInstanceOf(ApiError.class).hasMessageContaining("Nieautoryzowany");
    }

    @Test
    void malformedRecordsAreSkipped() {
        var rows = json("""
                [{"Lines": "134", "Brigade": "1", "VehicleNumber": "1", "Lat": "x", "Lon": 1, "Time": "2026-12-06 12:00:00"},
                 {"Lines": "134"}]""");
        assertThat(Payloads.parsePositions(rows, null)).isEmpty();
    }

    @Test
    void gtfsRtJson() throws Exception {
        var rt = Payloads.parseRt(file("rt_positions.json"));
        assertThat(rt.get("1918").tripId()).startsWith("2026-12-06:134:");
    }

    /** Trams and buses share their numbers: a tram's vehicle id gets a T, in the positions and in GTFS-RT alike. */
    @Test
    void tramsAndBusesWithTheSameNumberStayApart() {
        String row = "{\"VehicleNumber\":\"4220\",\"Brigade\":\"3\",\"Time\":\"2026-12-28 10:00:00\",\"Lat\":52.2,\"Lon\":21.0,\"Lines\":";
        var readings = Payloads.parsePositions(json("[" + row + "\"14\"}," + row + "\"134\"}]"), null);
        assertThat(readings).extracting(r -> r.vehicle()).containsExactly("T4220", "4220");

        var rt = Payloads.parseRt(json("""
                {"positions": [
                  {"side_number": "4220", "trip_id": "2026-12-28:14:PcS:3:1033", "timestamp": "2026-12-28T10:00:00+01:00"},
                  {"side_number": "4220", "trip_id": "2026-12-28:134:PcS:3:1001", "timestamp": "2026-12-28T10:00:00+01:00"}]}"""));
        assertThat(rt.get("T4220").tripId()).contains(":14:");
        assertThat(rt.get("4220").tripId()).contains(":134:");
    }
}
