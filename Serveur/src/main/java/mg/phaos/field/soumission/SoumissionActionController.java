package mg.phaos.field.soumission;

import java.util.Map;
import java.util.UUID;
import mg.phaos.field.soumission.SoumissionActionService.ActionRefusee;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Actions du superviseur (process P2). Toutes en POST avec un corps JSON.
 * POST /api/soumissions/{id}/corrections   {"champ","valeur","motif","auteur","idAnomalie"?}
 * POST /api/anomalies/{id}/resoudre        {"motif","auteur"}
 * POST /api/anomalies/{id}/ignorer         {"motif","auteur"}
 * POST /api/soumissions/{id}/valider       {"commentaire"?,"auteur"}
 * POST /api/soumissions/{id}/rejeter       {"motif","auteur"}
 */
@RestController
@RequestMapping("/api")
public class SoumissionActionController {

    private final SoumissionActionService service;

    public SoumissionActionController(SoumissionActionService service) {
        this.service = service;
    }

    public record CorpsCorrection(String champ, String valeur, String motif, String auteur, UUID idAnomalie) {}

    public record CorpsMotif(String motif, String auteur) {}

    public record CorpsValidation(String commentaire, String auteur) {}

    @PostMapping("/soumissions/{id}/corrections")
    public Map<String, Object> corriger(@PathVariable UUID id, @RequestBody CorpsCorrection c) {
        return service.corriger(id, c.champ(), c.valeur(), c.motif(), c.auteur(), c.idAnomalie());
    }

    @PostMapping("/anomalies/{id}/resoudre")
    public Map<String, Object> resoudre(@PathVariable UUID id, @RequestBody CorpsMotif c) {
        return service.traiterAnomalie(id, true, c.motif(), c.auteur());
    }

    @PostMapping("/anomalies/{id}/ignorer")
    public Map<String, Object> ignorer(@PathVariable UUID id, @RequestBody CorpsMotif c) {
        return service.traiterAnomalie(id, false, c.motif(), c.auteur());
    }

    @PostMapping("/soumissions/{id}/valider")
    public Map<String, Object> valider(@PathVariable UUID id, @RequestBody CorpsValidation c) {
        return service.valider(id, c.commentaire(), c.auteur());
    }

    @PostMapping("/soumissions/{id}/rejeter")
    public Map<String, Object> rejeter(@PathVariable UUID id, @RequestBody CorpsMotif c) {
        return service.rejeter(id, c.motif(), c.auteur());
    }

    @ExceptionHandler(ActionRefusee.class)
    public ResponseEntity<Map<String, String>> refus(ActionRefusee e) {
        return ResponseEntity.status(e.statut()).body(Map.of("message", e.getMessage()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>> corpsIllisible(HttpMessageNotReadableException e) {
        return ResponseEntity.badRequest().body(Map.of("message",
                "Corps JSON absent ou mal formé : vérifier l'onglet Body (raw, JSON)"));
    }
}
