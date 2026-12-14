package pl.kiedydojade.adapter.web;

import org.springframework.stereotype.Service;
import pl.kiedydojade.config.KiedyProperties;

/** The map's base layer: the keyed tiles when an API key is set, the free fallback otherwise. */
@Service
class MapService {
    private final KiedyProperties props;

    MapService(KiedyProperties props) {
        this.props = props;
    }

    WebJson.Basemap basemap() {
        var b = props.basemap();
        String key = b.cartoApiKey() == null ? "" : b.cartoApiKey().strip();
        var tiles = key.isEmpty() ? b.fallback() : b.keyed();
        return new WebJson.Basemap(tiles.url().replace("{key}", key), tiles.subdomains(), tiles.attribution(),
                key.isEmpty());
    }
}
