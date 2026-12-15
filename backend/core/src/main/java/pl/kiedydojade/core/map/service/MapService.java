package pl.kiedydojade.core.map.service;

import org.springframework.stereotype.Service;
import pl.kiedydojade.core.bus.service.WebJson;
import pl.kiedydojade.core.config.KiedyProperties;

/** The map's base layer: the keyed tiles when an API key is set, the free fallback otherwise. */
@Service
public class MapService {
    private final KiedyProperties props;

    public MapService(KiedyProperties props) {
        this.props = props;
    }

    public WebJson.Basemap basemap() {
        var b = props.basemap();
        String key = b.cartoApiKey() == null ? "" : b.cartoApiKey().strip();
        var tiles = key.isEmpty() ? b.fallback() : b.keyed();
        return new WebJson.Basemap(tiles.url().replace("{key}", key), tiles.subdomains(), tiles.attribution(),
                tiles.maxNativeZoom(), key.isEmpty());
    }
}
