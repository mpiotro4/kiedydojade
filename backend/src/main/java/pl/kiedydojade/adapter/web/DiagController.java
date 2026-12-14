package pl.kiedydojade.adapter.web;

import java.util.List;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The diagnostics page and its JSON endpoints. */
@RestController
class DiagController {
    private final DiagService service;

    DiagController(DiagService service) {
        this.service = service;
    }

    @GetMapping("/diagnostyka")
    ResponseEntity<Resource> page() {
        return ResponseEntity.ok().contentType(new MediaType("text", "html", java.nio.charset.StandardCharsets.UTF_8))
                .body(new ClassPathResource("static/diagnostics.html"));
    }

    @GetMapping("/api/diag")
    DiagJson.Diag diag() {
        return service.diag();
    }

    @GetMapping("/api/diag/logs")
    List<DiagJson.LogLine> logs(@RequestParam(defaultValue = "INFO") String level,
                                @RequestParam(defaultValue = "200") int limit) {
        return service.logs(level, limit);
    }
}
