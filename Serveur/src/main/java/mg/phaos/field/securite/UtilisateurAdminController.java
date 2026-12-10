package mg.phaos.field.securite;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import mg.phaos.field.securite.UtilisateurAdminService.CompteCree;
import mg.phaos.field.securite.UtilisateurAdminService.CompteModifie;
import mg.phaos.field.securite.UtilisateurAdminService.IdentifiantsEnvoyes;
import mg.phaos.field.securite.UtilisateurAdminService.ModificationCompte;
import mg.phaos.field.securite.UtilisateurAdminService.MotDePasseReinitialise;
import mg.phaos.field.securite.UtilisateurAdminService.NouveauCompte;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Réservé au rôle ADMIN (voir SecuriteConfig). Les erreurs sont traitées par GestionnaireErreurs.
 * GET  /api/admin/utilisateurs
 * POST /api/admin/utilisateurs                              {"nom","prenom","email","role","compteKobo"}
 * PUT  /api/admin/utilisateurs/{id}                         {"role","statut","compteKobo"}   (champs facultatifs)
 * POST /api/admin/utilisateurs/{id}/reinitialiser           (aucun body)
 * POST /api/admin/utilisateurs/{id}/envoyer-identifiants    {"motDePasseTemporaire"}
 */
@RestController
@RequestMapping("/api/admin/utilisateurs")
public class UtilisateurAdminController {

    private final UtilisateurAdminService service;

    public UtilisateurAdminController(UtilisateurAdminService service) {
        this.service = service;
    }

    public record DemandeEnvoiIdentifiants(String motDePasseTemporaire) {}

    @GetMapping
    public List<Map<String, Object>> liste() {
        return service.liste();
    }

    @PostMapping
    public CompteCree creer(@RequestBody NouveauCompte demande, Authentication auth) {
        return service.creer(demande, auth.getName());
    }

    @PutMapping("/{id}")
    public CompteModifie modifier(@PathVariable UUID id, @RequestBody ModificationCompte demande, Authentication auth) {
        return service.modifier(id, demande, auth.getName());
    }

    @PostMapping("/{id}/reinitialiser")
    public MotDePasseReinitialise reinitialiser(@PathVariable UUID id, Authentication auth) {
        return service.reinitialiser(id, auth.getName());
    }

    @PostMapping("/{id}/envoyer-identifiants")
    public IdentifiantsEnvoyes envoyerIdentifiants(@PathVariable UUID id, @RequestBody DemandeEnvoiIdentifiants demande,
                                                   Authentication auth) {
        return service.envoyerIdentifiants(id, demande.motDePasseTemporaire(), auth.getName());
    }
}