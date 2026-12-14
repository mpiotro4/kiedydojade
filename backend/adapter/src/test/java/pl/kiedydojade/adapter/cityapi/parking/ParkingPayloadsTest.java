package pl.kiedydojade.adapter.cityapi.parking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import pl.kiedydojade.adapter.cityapi.ApiError;
import pl.kiedydojade.adapter.cityapi.ApiJson;

class ParkingPayloadsTest {
    @Test
    void parsesTheDbstoreLayoutWhateverTheKeySpelling() throws Exception {
        var json = ApiJson.MAPPER.readTree("""
                {"result":[{"values":[{"key":"Nazwa","value":"P+R Młociny"},{"key":"Liczba_wolnych_miejsc","value":"41"},
                {"key":"Liczba_miejsc","value":"600"},{"key":"Szerokość","value":"52,29"},{"key":"Długość","value":"20.93"}]},
                {"values":[{"key":"nazwa","value":"bez licznika"}]}]}""");
        var spots = ParkingPayloads.parse(json);
        assertThat(spots).hasSize(1);
        var s = spots.getFirst();
        assertThat(s.name()).isEqualTo("P+R Młociny");
        assertThat(s.free()).isEqualTo(41);
        assertThat(s.capacity()).isEqualTo(600);
        assertThat(s.lat()).isEqualTo(52.29);
        assertThat(s.lon()).isEqualTo(20.93);
    }

    @Test
    void parsesPlainObjectsAndAnErrorString() throws Exception {
        var spots = ParkingPayloads.parse(ApiJson.MAPPER.readTree("[{\"id\":\"7\",\"name\":\"A\",\"free_spaces\":3}]"));
        assertThat(spots.getFirst().id()).isEqualTo("7");
        assertThat(spots.getFirst().free()).isEqualTo(3);
        assertThatThrownBy(() -> ParkingPayloads.parse(ApiJson.MAPPER.readTree("{\"result\":\"Błędny apikey\"}")))
                .isInstanceOf(ApiError.class).hasMessageContaining("Błędny apikey");
    }

    @Test
    void parsesTheCarParksLayoutTheCityEndpointReallyReturns() throws Exception {
        var spots = ParkingPayloads.parse(ApiJson.MAPPER.readTree("""
                {"Status":1,"Timestamp":"2026-12-11T22:39:05","carParks":[{"name":"Parking na Pl. Żelaznej Bramy",
                "latitude":"52.239560","longitude":"21.001779","total_places":[{"level":"0","standard":47,"disabled":0,"electric":0}],
                "free_places_total":{"public":34,"disabled":0,"electric":0}}]}"""));
        assertThat(spots).hasSize(1);
        assertThat(spots.getFirst().free()).isEqualTo(34);
        assertThat(spots.getFirst().capacity()).isEqualTo(47);
    }

    @Test
    void parsesTheParkingsLayoutOfTheCityEndpoint()throws Exception {
        var spots = ParkingPayloads.parse(ApiJson.MAPPER.readTree("""
                {"Parkings":[{"name":"Parking na Pl. Żelaznej Bramy","latitude":"52.239560","longitude":"21.001779",
                "tariffs":[{"VehicleType":"Motor"}],"total_places":[{"level":"0","standard":47,"disabled":0,"electric":0}],
                "free_places_total":{"public":12,"disabled":0,"electric":0}}]}"""));
        assertThat(spots).hasSize(1);
        var s = spots.getFirst();
        assertThat(s.id()).isEqualTo("Parking na Pl. Żelaznej Bramy");
        assertThat(s.free()).isEqualTo(12);
        assertThat(s.capacity()).isEqualTo(47);
        assertThat(s.lat()).isEqualTo(52.23956);
        assertThat(s.lon()).isEqualTo(21.001779);
    }
}
