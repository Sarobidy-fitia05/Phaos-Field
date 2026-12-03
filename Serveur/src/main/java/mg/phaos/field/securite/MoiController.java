package mg.phaos.field.securite;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** GET /api/moi : l'utilisateur connecté (nom affiché dans l'interface, rôles pour griser les boutons). */
@RestController
public class MoiController {

    private final JdbcTemplate jdbc;

    public MoiController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/api/moi")
    public Map<String, Object> moi(Authentication auth) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("email", auth.getName());
        List<Map<String, Object>> l = jdbc.queryForList(
                "SELECT nom, prenom FROM phaos.utilisateur WHERE lower(email) = lower(?)", auth.getName());
        if (!l.isEmpty()) {
            Object prenom = l.get(0).get("prenom");
            m.put("nom", (prenom == null ? "" : prenom + " ") + l.get(0).get("nom"));
        }
        m.put("roles", auth.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .map(a -> a.replaceFirst("^ROLE_", "")).sorted().toList());
        return m;
    }
}
