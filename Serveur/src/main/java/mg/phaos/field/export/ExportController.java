package mg.phaos.field.export;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import mg.phaos.field.export.ExportService.ExportRefuse;
import mg.phaos.field.export.ExportService.FichierCsv;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET /api/exports/csv?mission=&site=           télécharge le CSV des soumissions validées (et l'enregistre)
 * GET /api/exports                              journal des exports
 */
@RestController
@RequestMapping("/api/exports")
public class ExportController {

    private final ExportService service;

    public ExportController(ExportService service) {
        this.service = service;
    }

    @GetMapping("/csv")
    public ResponseEntity<byte[]> csv(@RequestParam(required = false) String mission,
                                      @RequestParam(required = false) String site,
                                      Authentication auth) {
        // Le demandeur de l'export est l'utilisateur connecté
        FichierCsv f = service.exporterCsv(mission, site, auth.getName());
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(f.nom(), StandardCharsets.UTF_8).build().toString())
                .header("X-Nombre-Lignes", String.valueOf(f.lignes()))
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(f.contenu().getBytes(StandardCharsets.UTF_8));
    }

    @GetMapping
    public List<Map<String, Object>> exports() {
        return service.exports();
    }

    @ExceptionHandler(ExportRefuse.class)
    public ResponseEntity<Map<String, String>> refus(ExportRefuse e) {
        return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
    }
}
