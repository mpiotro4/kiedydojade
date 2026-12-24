package pl.kiedydojade.adapter.web.diagnostics;

import java.util.List;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pl.kiedydojade.adapter.web.Pages;
import pl.kiedydojade.core.diagnostics.service.DiagJson;
import pl.kiedydojade.core.diagnostics.service.DiagService;
import pl.kiedydojade.domain.enums.Language;

/** The diagnostics page and its JSON; the content comes from {@link DiagService}. */
@RestController
class DiagController {
    private final DiagService diag;

    DiagController(DiagService diag) {
        this.diag = diag;
    }

    /**
     * For an outside uptime monitor, public (deploy/Caddyfile): 200 while new bus readings arrive, 503 when they
     * stopped. Only a word, nothing about the server.
     */
    @GetMapping("/health")
    ResponseEntity<String> health() {
        return diag.healthy() ? ResponseEntity.ok("ok")
                : ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body("no new data");
    }

    @GetMapping("/diagnostyka")
    ResponseEntity<Resource> page() {
        return Pages.html("diagnostics.html");
    }

    @GetMapping("/api/diag")
    DiagJson.Diag diag(@RequestHeader(name = HttpHeaders.ACCEPT_LANGUAGE, required = false) String acceptLanguage) {
        return diag.diag(Language.fromHeader(acceptLanguage));
    }

    @GetMapping("/api/diag/logs")
    List<DiagJson.LogLine> logs(@RequestParam(defaultValue = "INFO") String level,
                                @RequestParam(defaultValue = "200") int limit) {
        return diag.logs(level, Math.max(1, Math.min(limit, 1000)));
    }
}
