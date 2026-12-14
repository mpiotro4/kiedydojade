package pl.kiedydojade.adapter.cityapi.parking;

import java.time.Duration;
import java.util.List;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import pl.kiedydojade.adapter.cityapi.ApiError;
import pl.kiedydojade.adapter.cityapi.ApiJson;
import pl.kiedydojade.domain.parking.ParkingSpot;
import pl.kiedydojade.core.parking.port.ParkingSource;

/** Free parking spaces from the city's open-data API (get_m_parkingi_wolne_miejsca: POST, key in the Authorization header). */
public final class LiveParkingSource implements ParkingSource {
    private final RestClient http;
    private final String url;
    private final String apiKey;

    public LiveParkingSource(String url, String apiKey) {
        var factory = new JdkClientHttpRequestFactory();
        factory.setReadTimeout(Duration.ofSeconds(20));
        this.http = RestClient.builder().requestFactory(factory).build();
        this.url = url;
        this.apiKey = apiKey;
    }

    @Override
    public List<ParkingSpot> fetch() {
        try {
            String body = http.post().uri(url).header("Authorization", apiKey).retrieve().body(String.class);
            return ParkingPayloads.parse(ApiJson.MAPPER.readTree(body));
        } catch (ApiError e) {
            throw e;
        } catch (Exception e) {
            throw new ApiError("Parking API failed: " + e, e);
        }
    }
}
