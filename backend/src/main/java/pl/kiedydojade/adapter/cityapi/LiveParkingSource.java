package pl.kiedydojade.adapter.cityapi;

import java.time.Duration;
import java.util.List;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import pl.kiedydojade.domain.model.ParkingSpot;
import pl.kiedydojade.domain.port.ParkingSource;

/** Free parking spaces from the city's open-data API (dbstore_get, key as the apikey parameter). */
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
            String body = http.get().uri(url, b -> b.queryParam("apikey", apiKey).build()).retrieve().body(String.class);
            return ParkingPayloads.parse(Payloads.JSON.readTree(body));
        } catch (ApiError e) {
            throw e;
        } catch (Exception e) {
            throw new ApiError("Parking API failed: " + e, e);
        }
    }
}
