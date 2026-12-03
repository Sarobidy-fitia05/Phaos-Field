package mg.phaos.field.securite;

import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Administration des comptes depuis l'application (rôle ADMIN), sans SQL.
 * <ul>
 *   <li>Un compte qui se connecte reçoit un mot de passe TEMPORAIRE, montré une seule fois à l'administrateur
 *       et à changer à la première connexion : personne d'autre que l'utilisateur ne connaît son mot de passe final.</li>
 *   <li>Un enquêteur n'a pas de mot de passe PHAOS FIELD : seulement son identifiant KoboCollect.</li>
 *   <li>On ne supprime jamais un compte : on le désactive (l'historique de ses actions reste lisible).</li>
 *   <li>Le dernier administrateur actif ne peut pas être désactivé ni perdre son rôle.</li>
 * </ul>
 */
@Service
public class UtilisateurAdminService {

    public static final Set<String> ROLES = Set.of("ADMIN", "DIRECTION", "DATA_MANAGER", "CHEF_MISSION",
            "SUPERVISEUR", "ANALYSTE", "ENQUETEUR");
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789";
    private static final SecureRandom HASARD = new SecureRandom();

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final PasswordEncoder encodeur;

    public UtilisateurAdminService(JdbcTemplate jdbc, TransactionTemplate tx, PasswordEncoder encodeur) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.encodeur = encodeur;
    }

    public static class AdminRefus extends RuntimeException {
        private final HttpStatus statut;

        public AdminRefus(HttpStatus statut, String message) {
            super(message);
            this.statut = statut;
        }

        public HttpStatus statut() {
            return statut;
        }
    }

    public List<Map<String, Object>> liste() {
        return jdbc.queryForList("""
                SELECT u.id_utilisateur AS id, u.nom, u.prenom, u.email, u.nom_utilisateur_kobo AS compte_kobo,
                       u.statut, r.code_role AS role, u.mot_de_passe_hash IS NOT NULL AS peut_se_connecter,
                       u.doit_changer_mdp, u.date_creation
                FROM phaos.utilisateur u LEFT JOIN phaos.role r ON r.id_role = u.id_role_global
                ORDER BY u.statut, r.code_role NULLS LAST, u.nom""");
    }

    public Map<String, Object> creer(String nom, String prenom, String email, String role, String compteKobo, String auteur) {
        String n = obligatoire(nom, "nom");
        String e = obligatoire(email, "email").toLowerCase();
        String r = role(role);
        if (!e.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            throw new AdminRefus(HttpStatus.BAD_REQUEST, "Email invalide : " + email);
        }
        String kobo = vide(compteKobo) ? null : compteKobo.trim();
        if ("ENQUETEUR".equals(r) && kobo == null) {
            throw new AdminRefus(HttpStatus.BAD_REQUEST, "Un enquêteur doit avoir son identifiant KoboCollect");
        }
        String temporaire = "ENQUETEUR".equals(r) ? null : genererMotDePasse();
        return tx.execute(t -> {
            UUID id;
            try {
                id = jdbc.queryForObject("""
                        INSERT INTO phaos.utilisateur (nom, prenom, email, nom_utilisateur_kobo, mot_de_passe_hash,
                                                       doit_changer_mdp, id_role_global)
                        VALUES (?, ?, ?, ?, ?, ?, (SELECT id_role FROM phaos.role WHERE code_role = ?))
                        RETURNING id_utilisateur""", UUID.class,
                        n, vide(prenom) ? null : prenom.trim(), e, kobo,
                        temporaire == null ? null : encodeur.encode(temporaire), temporaire != null, r);
            } catch (DuplicateKeyException ex) {
                throw new AdminRefus(HttpStatus.CONFLICT, "Email ou identifiant Kobo déjà utilisé");
            }
            journal("UTILISATEUR_CREE", id, auteur, Map.of("email", e, "role", r));
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("id", id);
            res.put("email", e);
            res.put("role", r);
            res.put("motDePasseTemporaire", temporaire);
            return res;
        });
    }

    public Map<String, Object> modifier(UUID id, String role, String statut, String compteKobo, String auteur) {
        return tx.execute(t -> {
            Map<String, Object> u = utilisateur(id);
            String nouveauRole = vide(role) ? (String) u.get("role") : role(role);
            if (nouveauRole == null) {
                throw new AdminRefus(HttpStatus.BAD_REQUEST, "Ce compte n'a pas encore de rôle : le champ « role » est obligatoire");
            }
            String nouveauStatut = vide(statut) ? (String) u.get("statut") : statut.trim();
            if (!Set.of("actif", "inactif").contains(nouveauStatut)) {
                throw new AdminRefus(HttpStatus.BAD_REQUEST, "Statut inconnu : " + statut);
            }
            boolean perdAdmin = "ADMIN".equals(u.get("role")) && "actif".equals(u.get("statut"))
                    && (!"ADMIN".equals(nouveauRole) || !"actif".equals(nouveauStatut));
            if (perdAdmin && adminsActifs() <= 1) {
                throw new AdminRefus(HttpStatus.CONFLICT,
                        "Impossible : c'est le dernier administrateur actif. Nommer d'abord un autre administrateur.");
            }
            String kobo = compteKobo == null ? (String) u.get("compte_kobo") : (vide(compteKobo) ? null : compteKobo.trim());
            try {
                jdbc.update("""
                        UPDATE phaos.utilisateur SET statut = ?, nom_utilisateur_kobo = ?,
                               id_role_global = (SELECT id_role FROM phaos.role WHERE code_role = ?)
                        WHERE id_utilisateur = ?""", nouveauStatut, kobo, nouveauRole, id);
            } catch (DuplicateKeyException ex) {
                throw new AdminRefus(HttpStatus.CONFLICT, "Identifiant Kobo déjà utilisé par un autre compte");
            }
            journal("UTILISATEUR_MODIFIE", id, auteur, Map.of("role", nouveauRole, "statut", nouveauStatut));
            return Map.of("id", id, "role", nouveauRole, "statut", nouveauStatut);
        });
    }

    public Map<String, Object> reinitialiser(UUID id, String auteur) {
        return tx.execute(t -> {
            Map<String, Object> u = utilisateur(id);
            if ("ENQUETEUR".equals(u.get("role"))) {
                throw new AdminRefus(HttpStatus.BAD_REQUEST, "Un enquêteur n'a pas de mot de passe PHAOS FIELD");
            }
            String temporaire = genererMotDePasse();
            jdbc.update("UPDATE phaos.utilisateur SET mot_de_passe_hash = ?, doit_changer_mdp = true WHERE id_utilisateur = ?",
                    encodeur.encode(temporaire), id);
            journal("MOT_DE_PASSE_REINITIALISE", id, auteur, Map.of("email", u.get("email")));
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("id", id);
            res.put("email", u.get("email"));
            res.put("motDePasseTemporaire", temporaire);
            return res;
        });
    }

    // ---------------------------------------------------------------- outils

    private Map<String, Object> utilisateur(UUID id) {
        List<Map<String, Object>> l = jdbc.queryForList("""
                SELECT u.email, u.statut, u.nom_utilisateur_kobo AS compte_kobo, r.code_role AS role
                FROM phaos.utilisateur u LEFT JOIN phaos.role r ON r.id_role = u.id_role_global
                WHERE u.id_utilisateur = ? FOR UPDATE OF u""", id);
        if (l.isEmpty()) {
            throw new AdminRefus(HttpStatus.NOT_FOUND, "Utilisateur introuvable : " + id);
        }
        return l.get(0);
    }

    private int adminsActifs() {
        Integer n = jdbc.queryForObject("""
                SELECT count(*) FROM phaos.utilisateur u JOIN phaos.role r ON r.id_role = u.id_role_global
                WHERE r.code_role = 'ADMIN' AND u.statut = 'actif' AND u.mot_de_passe_hash IS NOT NULL""", Integer.class);
        return n == null ? 0 : n;
    }

    private void journal(String action, UUID id, String auteur, Map<String, Object> details) {
        StringBuilder json = new StringBuilder("{");
        details.forEach((k, v) -> json.append(json.length() > 1 ? "," : "").append('"').append(k).append("\":\"")
                .append(String.valueOf(v).replace("\\", "\\\\").replace("\"", "\\\"")).append('"'));
        json.append('}');
        jdbc.update("""
                INSERT INTO phaos.journal_audit (action, type_entite, id_entite, resultat, details, id_utilisateur)
                VALUES (?, 'utilisateur', ?, 'succes', ?::jsonb,
                        (SELECT id_utilisateur FROM phaos.utilisateur WHERE lower(email) = lower(?)))""",
                action, id, json.toString(), auteur);
    }

    /** Mot de passe temporaire de 14 caractères, sans caractères ambigus (0/O, 1/l/I). */
    static String genererMotDePasse() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 14; i++) {
            sb.append(ALPHABET.charAt(HASARD.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    private static String role(String r) {
        String v = obligatoire(r, "role").toUpperCase();
        if (!ROLES.contains(v)) {
            throw new AdminRefus(HttpStatus.BAD_REQUEST, "Rôle inconnu : " + r + ". Rôles possibles : " + ROLES);
        }
        return v;
    }

    private static String obligatoire(String v, String nom) {
        if (vide(v)) {
            throw new AdminRefus(HttpStatus.BAD_REQUEST, "Le champ « " + nom + " » est obligatoire");
        }
        return v.trim();
    }

    private static boolean vide(String v) {
        return v == null || v.isBlank();
    }
}
