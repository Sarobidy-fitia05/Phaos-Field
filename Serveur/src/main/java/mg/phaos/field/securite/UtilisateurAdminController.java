package mg.phaos.field.securite;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import mg.phaos.field.securite.UtilisateurAdminService.AdminRefus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Réservé au rôle ADMIN (voir SecuriteConfig).
 * GET  /api/admin/utilisateurs
 * POST /api/admin/utilisateurs                       {"nom","prenom","email","role","compteKobo"}
 * PUT  /api/admin/utilisateurs/{id}                  {"role","statut","compteKobo"}   (champs facultatifs)
 * POST /api/admin/utilisateurs/{id}/reinitialiser    (aucun body)
 */
@RestController
@RequestMapping("/api/admin/utilisateurs")
public class UtilisateurAdminController {

    private final UtilisateurAdminService service;

    public UtilisateurAdminController(UtilisateurAdminService service) {
        this.service = service;
    }

    public record CorpsCreation(String nom, String prenom, String email, String role, String compteKobo) {}

    public record CorpsModification(String role, String statut, String compteKobo) {}

    @GetMapping
    public List<Map<String, Object>> liste() {
        return service.liste();
    }

    @PostMapping
    public Map<String, Object> creer(@RequestBody CorpsCreation c, Authentication auth) {
        return service.creer(c.nom(), c.prenom(), c.email(), c.role(), c.compteKobo(), auth.getName());
    }

    @PutMapping("/{id}")
    public Map<String, Object> modifier(@PathVariable UUID id, @RequestBody CorpsModification c, Authentication auth) {
        return service.modifier(id, c.role(), c.statut(), c.compteKobo(), auth.getName());
    }

    @PostMapping("/{id}/reinitialiser")
    public Map<String, Object> reinitialiser(@PathVariable UUID id, Authentication auth) {
        return service.reinitialiser(id, auth.getName());
    }

    @ExceptionHandler(AdminRefus.class)
    public ResponseEntity<Map<String, String>> refus(AdminRefus e) {
        return ResponseEntity.status(e.statut()).body(Map.of("message", e.getMessage()));
    }
}
