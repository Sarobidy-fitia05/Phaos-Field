package mg.phaos.field.securite;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import java.util.Map;
import mg.phaos.field.commun.JournalAudit;
import mg.phaos.field.commun.JournalAudit.Evenement;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Premier administrateur, créé automatiquement au démarrage : plus besoin de SQL ni de la personne
 * qui a développé l'application pour ouvrir le premier accès.
 * <ul>
 *   <li>Variables d'environnement : PHAOS_ADMIN_EMAIL et PHAOS_ADMIN_MOT_DE_PASSE_INITIAL.</li>
 *   <li>N'agit QUE s'il n'existe aucun administrateur actif pouvant se connecter : un administrateur
 *       existant n'est jamais modifié, et relancer l'application ne change rien.</li>
 *   <li>Le mot de passe initial doit être changé à la première connexion ; il n'est jamais écrit dans les journaux.</li>
 * </ul>
 * Une fois l'administrateur créé, retirer PHAOS_ADMIN_MOT_DE_PASSE_INITIAL des variables du serveur.
 */
@Component
public class AdminInitial implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminInitial.class);

    private final JdbcTemplate jdbc;
    private final PasswordEncoder encodeur;
    private final JournalAudit journal;
    private final String email;
    private final String motDePasse;

    public AdminInitial(JdbcTemplate jdbc, PasswordEncoder encodeur, JournalAudit journal,
                        @Value("${phaos.admin.email:}") String email,
                        @Value("${phaos.admin.mot-de-passe-initial:}") String motDePasse) {
        this.jdbc = jdbc;
        this.encodeur = encodeur;
        this.journal = journal;
        this.email = email == null ? "" : email.trim();
        this.motDePasse = motDePasse == null ? "" : motDePasse;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            Integer admins = jdbc.queryForObject("""
                    SELECT count(*) FROM phaos.utilisateur u JOIN phaos.role r ON r.id_role = u.id_role_global
                    WHERE r.code_role = 'ADMIN' AND u.statut = 'actif' AND u.mot_de_passe_hash IS NOT NULL""",
                    Integer.class);
            if (admins != null && admins > 0) {
                return;
            }
            if (email.isEmpty() || motDePasse.isEmpty()) {
                log.warn("Aucun administrateur PHAOS FIELD : définir PHAOS_ADMIN_EMAIL et "
                        + "PHAOS_ADMIN_MOT_DE_PASSE_INITIAL puis redémarrer pour créer le premier administrateur.");
                return;
            }
            if (motDePasse.length() < 12) {
                log.warn("PHAOS_ADMIN_MOT_DE_PASSE_INITIAL trop court (12 caractères minimum) : administrateur non créé.");
                return;
            }
            String hash = encodeur.encode(motDePasse);
            int maj = jdbc.update("""
                    UPDATE phaos.utilisateur SET mot_de_passe_hash = ?, statut = 'actif', doit_changer_mdp = true,
                           id_role_global = (SELECT id_role FROM phaos.role WHERE code_role = 'ADMIN')
                    WHERE lower(email) = lower(?)""", hash, email);
            if (maj == 0) {
                jdbc.update("""
                        INSERT INTO phaos.utilisateur (nom, email, mot_de_passe_hash, doit_changer_mdp, id_role_global)
                        VALUES ('Administrateur', ?, ?, true, (SELECT id_role FROM phaos.role WHERE code_role = 'ADMIN'))""",
                        email, hash);
            }
            journal.enregistrer(Evenement.reussite("ADMIN_INITIAL", "utilisateur", null, Map.of("email", email), null));
            log.info("Administrateur initial prêt : {} (mot de passe à changer à la première connexion). "
                    + "Retirer maintenant PHAOS_ADMIN_MOT_DE_PASSE_INITIAL des variables du serveur.", email);
        } catch (Exception e) {
            log.warn("Création de l'administrateur initial impossible : {} "
                    + "(la mise à jour sql/PHAOS_FIELD_V2_administration.sql a-t-elle été exécutée ?)", e.getMessage());
        }
    }
}
