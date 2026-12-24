package pl.kiedydojade.adapter.web.sources;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import pl.kiedydojade.core.sources.service.SourcesService;

/** Public (deploy/Caddyfile): every page names its data sources. */
@RestController
class SourcesController {
    private final SourcesService sources;

    SourcesController(SourcesService sources) {
        this.sources = sources;
    }

    @GetMapping("/api/sources")
    SourcesService.Sources sources() {
        return sources.sources();
    }
}
