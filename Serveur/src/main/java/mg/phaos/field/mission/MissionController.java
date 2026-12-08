package mg.phaos.field.mission;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import mg.phaos.field.mission.MissionService.DonneesMission;
import mg.phaos.field.mission.MissionService.NouveauMembre;
import mg.phaos.field.mission.MissionService.NouveauProjet;
import mg.phaos.field.mission.MissionService.NouveauSite;
import mg.phaos.field.mission.MissionService.Reference;
import mg.phaos.field.mission.MissionService.StatutMission;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Process P4 « Préparer la mission ». Lecture pour tout utilisateur connecté ; écriture pour
 * ADMIN, DATA_MANAGER et CHEF_MISSION (voir SecuriteConfig). Erreurs traitées par GestionnaireErreurs.
 *
 * GET  /api/projets                          POST /api/projets            {"nom","client","typeProjet","dateDebut","dateFin"}
 * GET  /api/missions                         POST /api/missions           {"codeProjet","nom","typeMission","zone","objectif","dateDebutPrevue","dateFinPrevue"}
 * GET  /api/missions/{id}                    PUT  /api/missions/{id}      (mêmes champs, sans codeProjet)
 * POST /api/missions/{id}/demarrer           POST /api/missions/{id}/cloturer          (aucun body)
 * POST /api/missions/{id}/sites              {"codeSite"}
 * POST /api/missions/{id}/equipes            {"nom"}
 * POST /api/missions/{id}/formulaires        {"codeFormulaire"}
 * POST /api/equipes/{id}/membres             {"email","role"}   role : ENQUETEUR | SUPERVISEUR | CHEF_MISSION
 * GET  /api/sites?projet=                    POST /api/sites              {"codeProjet","code","nom","typeSite","localite","region","latitude","longitude"}
 * GET  /api/missions/candidats               personnes actives pouvant rejoindre une équipe
 */
@RestController
@RequestMapping("/api")
public class MissionController {

    private final MissionService service;

    public MissionController(MissionService service) {
        this.service = service;
    }

    public record CorpsSite(String codeSite) {}

    public record CorpsEquipe(String nom) {}

    public record CorpsFormulaire(String codeFormulaire) {}

    @GetMapping("/projets")
    public List<Map<String, Object>> projets() {
        return service.projets();
    }

    @PostMapping("/projets")
    public Reference creerProjet(@RequestBody NouveauProjet corps, Authentication auth) {
        return service.creerProjet(corps, auth.getName());
    }

    @GetMapping("/missions")
    public List<Map<String, Object>> missions() {
        return service.missions();
    }

    @GetMapping("/missions/candidats")
    public List<Map<String, Object>> candidats() {
        return service.candidats();
    }

    @GetMapping("/missions/{id}")
    public Map<String, Object> dossier(@PathVariable UUID id) {
        return service.dossier(id);
    }

    @PostMapping("/missions")
    public Reference creerMission(@RequestBody DonneesMission corps, Authentication auth) {
        return service.creerMission(corps, auth.getName());
    }

    @PutMapping("/missions/{id}")
    public Reference modifierMission(@PathVariable UUID id, @RequestBody DonneesMission corps, Authentication auth) {
        return service.modifierMission(id, corps, auth.getName());
    }

    @PostMapping("/missions/{id}/demarrer")
    public StatutMission demarrer(@PathVariable UUID id, Authentication auth) {
        return service.demarrer(id, auth.getName());
    }

    @PostMapping("/missions/{id}/cloturer")
    public StatutMission cloturer(@PathVariable UUID id, Authentication auth) {
        return service.cloturer(id, auth.getName());
    }

    @PostMapping("/missions/{id}/sites")
    public Reference rattacherSite(@PathVariable UUID id, @RequestBody CorpsSite corps, Authentication auth) {
        return service.rattacherSite(id, corps.codeSite(), auth.getName());
    }

    @PostMapping("/missions/{id}/equipes")
    public Reference creerEquipe(@PathVariable UUID id, @RequestBody(required = false) CorpsEquipe corps, Authentication auth) {
        return service.creerEquipe(id, corps == null ? null : corps.nom(), auth.getName());
    }

    @PostMapping("/missions/{id}/formulaires")
    public Reference affecterFormulaire(@PathVariable UUID id, @RequestBody CorpsFormulaire corps, Authentication auth) {
        return service.affecterFormulaire(id, corps.codeFormulaire(), auth.getName());
    }

    @PostMapping("/equipes/{id}/membres")
    public Reference ajouterMembre(@PathVariable UUID id, @RequestBody NouveauMembre corps, Authentication auth) {
        return service.ajouterMembre(id, corps, auth.getName());
    }

    @GetMapping("/sites")
    public List<Map<String, Object>> sites(@RequestParam(required = false) String projet) {
        return service.sites(projet);
    }

    @PostMapping("/sites")
    public Reference creerSite(@RequestBody NouveauSite corps, Authentication auth) {
        return service.creerSite(corps, auth.getName());
    }
}
