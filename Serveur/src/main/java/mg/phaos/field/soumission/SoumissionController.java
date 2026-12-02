package mg.phaos.field.soumission;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import mg.phaos.field.soumission.SoumissionLectureService.Filtres;
import mg.phaos.field.soumission.SoumissionLectureService.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET /api/soumissions?mission=&site=&statut=&enqueteur=&du=AAAA-MM-JJ&au=AAAA-MM-JJ&page=0&taille=20
 * GET /api/soumissions/{id}          détail : données brutes / corrigées, anomalies, corrections, historique, médias
 * GET /api/referentiel               valeurs des filtres
 */
@RestController
@RequestMapping("/api")
public class SoumissionController {

    private final SoumissionLectureService service;

    public SoumissionController(SoumissionLectureService service) {
        this.service = service;
    }

    @GetMapping("/soumissions")
    public ResponseEntity<?> liste(
            @RequestParam(required = false) String mission,
            @RequestParam(required = false) String site,
            @RequestParam(required = false) String statut,
            @RequestParam(required = false) String enqueteur,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate du,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate au,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int taille) {
        if (statut != null && !statut.isBlank() && !SoumissionLectureService.STATUTS.contains(statut)) {
            return ResponseEntity.badRequest().body(Map.of("message",
                    "Statut inconnu : " + statut + ". Valeurs possibles : " + SoumissionLectureService.STATUTS));
        }
        Filtres f = new Filtres(vide(mission), vide(site), vide(statut), vide(enqueteur), du, au);
        Page p = service.liste(f, Math.max(page, 0), Math.min(Math.max(taille, 1), 100));
        return ResponseEntity.ok(p);
    }

    @GetMapping("/soumissions/{id}")
    public ResponseEntity<?> detail(@PathVariable UUID id) {
        Map<String, Object> d = service.detail(id);
        if (d == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "Soumission introuvable : " + id));
        }
        return ResponseEntity.ok(d);
    }

    @GetMapping("/referentiel")
    public Map<String, Object> referentiel() {
        return service.referentiel();
    }

    private static String vide(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }
}
