package mg.phaos.field.export;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import mg.phaos.field.export.ExportService.FichierExport;
import mg.phaos.field.export.ExportService.FormatExport;
import mg.phaos.field.export.ExportService.Perimetre;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET /api/exports/csv?mission=&site=           télécharge le CSV des soumissions validées (et l'enregistre)
 * GET /api/exports/json?mission=&site=          même chose en JSON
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
                                      @RequestParam(required = false) String site, Authentication auth) {
        return fichier(service.exporter(new Perimetre(mission, site), FormatExport.CSV, auth.getName()));
    }

    @GetMapping("/json")
    public ResponseEntity<byte[]> json(@RequestParam(required = false) String mission,
                                       @RequestParam(required = false) String site, Authentication auth) {
        return fichier(service.exporter(new Perimetre(mission, site), FormatExport.JSON, auth.getName()));
    }

    /** Le demandeur de l'export est l'utilisateur connecté ; le fichier est proposé en téléchargement. */
    private static ResponseEntity<byte[]> fichier(FichierExport f) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(f.nom(), StandardCharsets.UTF_8).build().toString())
                .header("X-Nombre-Lignes", String.valueOf(f.lignes()))
                .contentType(MediaType.parseMediaType(f.format().typeMime() + ";charset=UTF-8"))
                .body(f.contenu().getBytes(StandardCharsets.UTF_8));
    }

    @GetMapping
    public List<Map<String, Object>> exports() {
        return service.exports();
    }
}
