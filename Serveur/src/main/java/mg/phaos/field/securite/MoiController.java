package mg.phaos.field.securite;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET  /api/moi                 l'utilisateur connecté (nom, rôles, mot de passe à changer ?)
 * POST /api/moi/mot-de-passe    {"actuel","nouveau"} : chacun change lui-même son mot de passe
 */
@RestController
public class MoiController {

    private final JdbcTemplate jdbc;
    private final PasswordEncoder encodeur;

    public MoiController(JdbcTemplate jdbc, PasswordEncoder encodeur) {
        this.jdbc = jdbc;
        this.encodeur = encodeur;
    }

    @GetMapping("/api/moi")
    public Map<String, Object> moi(Authentication auth) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("email", auth.getName());
        List<Map<String, Object>> l = jdbc.queryForList(
                "SELECT nom, prenom, doit_changer_mdp FROM phaos.utilisateur WHERE lower(email) = lower(?)", auth.getName());
        if (!l.isEmpty()) {
            Object prenom = l.get(0).get("prenom");
            m.put("nom", (prenom == null ? "" : prenom + " ") + l.get(0).get("nom"));
            m.put("doitChangerMotDePasse", Boolean.TRUE.equals(l.get(0).get("doit_changer_mdp")));
        }
        m.put("roles", auth.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .map(a -> a.replaceFirst("^ROLE_", "")).sorted().toList());
        return m;
    }

    public record CorpsMotDePasse(String actuel, String nouveau) {}

    @PostMapping("/api/moi/mot-de-passe")
    public ResponseEntity<Map<String, String>> changer(@RequestBody CorpsMotDePasse c, Authentication auth) {
        if (c == null || c.actuel() == null || c.nouveau() == null) {
            return ResponseEntity.badRequest().body(Map.of("message", "Mot de passe actuel et nouveau obligatoires"));
        }
        if (c.nouveau().length() < 10) {
            return ResponseEntity.badRequest().body(Map.of("message", "Le nouveau mot de passe doit faire au moins 10 caractères"));
        }
        if (c.nouveau().equals(c.actuel())) {
            return ResponseEntity.badRequest().body(Map.of("message", "Le nouveau mot de passe doit être différent de l'actuel"));
        }
        String hash = jdbc.queryForObject(
                "SELECT mot_de_passe_hash FROM phaos.utilisateur WHERE lower(email) = lower(?)", String.class, auth.getName());
        if (hash == null || !encodeur.matches(c.actuel(), hash)) {
            return ResponseEntity.badRequest().body(Map.of("message", "Mot de passe actuel incorrect"));
        }
        jdbc.update("""
                UPDATE phaos.utilisateur SET mot_de_passe_hash = ?, doit_changer_mdp = false
                WHERE lower(email) = lower(?)""", encodeur.encode(c.nouveau()), auth.getName());
        jdbc.update("""
                INSERT INTO phaos.journal_audit (action, type_entite, resultat, id_utilisateur)
                VALUES ('MOT_DE_PASSE_CHANGE', 'utilisateur', 'succes',
                        (SELECT id_utilisateur FROM phaos.utilisateur WHERE lower(email) = lower(?)))""", auth.getName());
        return ResponseEntity.ok(Map.of("message", "Mot de passe changé"));
    }
}
