package mg.phaos.field.soumission;

import java.util.UUID;
import mg.phaos.field.soumission.SoumissionActionService.AnomalieTraitee;
import mg.phaos.field.soumission.SoumissionActionService.CorrectionEnregistree;
import mg.phaos.field.soumission.SoumissionActionService.DecisionPrise;
import mg.phaos.field.soumission.SoumissionActionService.DemandeCorrection;
import mg.phaos.field.soumission.SoumissionActionService.Traitement;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Actions du superviseur (process P2). Toutes en POST avec un corps JSON.
 * L'auteur de l'action est l'utilisateur connecté. Les erreurs sont traitées par GestionnaireErreurs.
 * POST /api/soumissions/{id}/corrections   {"champ","valeur","motif","idAnomalie"?}
 * POST /api/anomalies/{id}/resoudre        {"motif"}
 * POST /api/anomalies/{id}/ignorer         {"motif"}
 * POST /api/soumissions/{id}/valider       {"commentaire"?}   (corps facultatif)
 * POST /api/soumissions/{id}/rejeter       {"motif"}
 */
@RestController
@RequestMapping("/api")
public class SoumissionActionController {

    private final SoumissionActionService service;

    public SoumissionActionController(SoumissionActionService service) {
        this.service = service;
    }

    public record CorpsCorrection(String champ, String valeur, String motif, UUID idAnomalie) {}

    public record CorpsMotif(String motif) {}

    public record CorpsValidation(String commentaire) {}

    @PostMapping("/soumissions/{id}/corrections")
    public CorrectionEnregistree corriger(@PathVariable UUID id, @RequestBody CorpsCorrection corps, Authentication auth) {
        return service.corriger(new DemandeCorrection(id, corps.champ(), corps.valeur(), corps.motif(), corps.idAnomalie()),
                auth.getName());
    }

    @PostMapping("/anomalies/{id}/resoudre")
    public AnomalieTraitee resoudre(@PathVariable UUID id, @RequestBody CorpsMotif corps, Authentication auth) {
        return service.traiterAnomalie(id, Traitement.RESOUDRE, corps.motif(), auth.getName());
    }

    @PostMapping("/anomalies/{id}/ignorer")
    public AnomalieTraitee ignorer(@PathVariable UUID id, @RequestBody CorpsMotif corps, Authentication auth) {
        return service.traiterAnomalie(id, Traitement.IGNORER, corps.motif(), auth.getName());
    }

    @PostMapping("/soumissions/{id}/valider")
    public DecisionPrise valider(@PathVariable UUID id, @RequestBody(required = false) CorpsValidation corps,
                                 Authentication auth) {
        String commentaire = corps == null ? null : corps.commentaire();
        return service.valider(id, commentaire, auth.getName());
    }

    @PostMapping("/soumissions/{id}/rejeter")
    public DecisionPrise rejeter(@PathVariable UUID id, @RequestBody CorpsMotif corps, Authentication auth) {
        return service.rejeter(id, corps.motif(), auth.getName());
    }
}
