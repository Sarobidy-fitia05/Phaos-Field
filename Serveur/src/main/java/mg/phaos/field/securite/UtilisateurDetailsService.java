package mg.phaos.field.securite;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/**
 * Comptes de PHAOS FIELD : table phaos.utilisateur (identifiant = email).
 * Rôles = rôle global (id_role_global) + rôles tenus dans les missions (participer).
 * Un utilisateur sans mot de passe ou inactif ne peut pas se connecter.
 */
@Service
public class UtilisateurDetailsService implements UserDetailsService {

    private final JdbcTemplate jdbc;

    public UtilisateurDetailsService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public UserDetails loadUserByUsername(String email) {
        List<Map<String, Object>> l = jdbc.queryForList("""
                SELECT id_utilisateur, email, mot_de_passe_hash FROM phaos.utilisateur
                WHERE lower(email) = lower(?) AND statut = 'actif' AND mot_de_passe_hash IS NOT NULL""", email.trim());
        if (l.isEmpty()) {
            throw new UsernameNotFoundException("Compte inconnu, inactif ou sans mot de passe");
        }
        Map<String, Object> u = l.get(0);
        List<String> roles = jdbc.queryForList("""
                SELECT r.code_role FROM phaos.role r JOIN phaos.utilisateur u ON u.id_role_global = r.id_role
                WHERE u.id_utilisateur = ?
                UNION
                SELECT r.code_role FROM phaos.role r JOIN phaos.participer p ON p.id_role = r.id_role
                WHERE p.id_utilisateur = ?""", String.class, u.get("id_utilisateur"), u.get("id_utilisateur"));
        return User.withUsername((String) u.get("email"))
                .password((String) u.get("mot_de_passe_hash"))
                .roles(roles.toArray(String[]::new))
                .build();
    }
}
