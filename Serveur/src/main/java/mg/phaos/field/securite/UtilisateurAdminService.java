package mg.phaos.field.securite;

import java.security.SecureRandom;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import mg.phaos.field.commun.ErreurMetier;
import mg.phaos.field.commun.JournalAudit;
import mg.phaos.field.commun.JournalAudit.Evenement;
import mg.phaos.field.commun.Utilisateurs;
import mg.phaos.field.mail.EmailService;
import mg.phaos.field.mail.EnvoiEmailException;
import mg.phaos.field.mail.ModeleEmailIdentifiants;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Administration des comptes depuis l'application (rôle ADMIN), sans SQL.
 * <ul>
 *   <li>Un compte qui se connecte reçoit un mot de passe TEMPORAIRE, montré une seule fois à l'administrateur,
 *       envoyé par email à l'utilisateur quand l'administrateur le confirme, et à changer à la première connexion.</li>
 *   <li>Un enquêteur n'a pas de mot de passe PHAOS FIELD : seulement son identifiant KoboCollect.</li>
 *   <li>On ne supprime jamais un compte : on le désactive (l'historique de ses actions reste lisible).</li>
 *   <li>Le dernier administrateur actif ne peut pas être désactivé ni perdre son rôle.</li>
 * </ul>
 */
@Service
public class UtilisateurAdminService {

    public static final Set<String> ROLES = Set.of("ADMIN", "DIRECTION", "DATA_MANAGER", "CHEF_MISSION",
            "SUPERVISEUR", "ANALYSTE", "ENQUETEUR");
    private static final Set<String> STATUTS = Set.of("actif", "inactif");
    private static final String ALPHABET_SANS_AMBIGUITE = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789";
    private static final int LONGUEUR_MOT_DE_PASSE_TEMPORAIRE = 14;
    private static final SecureRandom HASARD = new SecureRandom();

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final PasswordEncoder encodeur;
    private final JournalAudit journal;
    private final Utilisateurs utilisateurs;
    private final EmailService emails;

    public UtilisateurAdminService(JdbcTemplate jdbc, TransactionTemplate transaction, PasswordEncoder encodeur,
                                   JournalAudit journal, Utilisateurs utilisateurs, EmailService emails) {
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.encodeur = encodeur;
        this.journal = journal;
        this.utilisateurs = utilisateurs;
        this.emails = emails;
    }

    // ------------------------------------------------------------------ demandes et résultats (immuables)

    public record NouveauCompte(String nom, String prenom, String email, String role, String compteKobo) {}

    public record ModificationCompte(String role, String statut, String compteKobo) {}

    /** motDePasseTemporaire est null pour un enquêteur. */
    public record CompteCree(UUID id, String email, String role, String motDePasseTemporaire) {}

    public record CompteModifie(UUID id, String role, String statut) {}

    public record MotDePasseReinitialise(UUID id, String email, String motDePasseTemporaire) {}

    public record IdentifiantsEnvoyes(UUID id, String email) {}

    private record CompteLu(String email, String statut, String compteKobo, String role) {}

    private record CompteATransmettre(String nomComplet, String email, String hashMotDePasse, boolean doitChangerMotDePasse) {}

    // ------------------------------------------------------------------ lecture

    public List<Map<String, Object>> liste() {
        return jdbc.queryForList("""
                SELECT u.id_utilisateur AS id, u.nom, u.prenom, u.email, u.nom_utilisateur_kobo AS compte_kobo,
                       u.statut, r.code_role AS role, u.mot_de_passe_hash IS NOT NULL AS peut_se_connecter,
                       u.doit_changer_mdp, u.date_creation
                FROM phaos.utilisateur u LEFT JOIN phaos.role r ON r.id_role = u.id_role_global
                ORDER BY u.statut, r.code_role NULLS LAST, u.nom""");
    }

    // ------------------------------------------------------------------ créer

    public CompteCree creer(NouveauCompte demande, String auteur) {
        NouveauCompte valide = valider(demande);
        String temporaire = "ENQUETEUR".equals(valide.role()) ? null : genererMotDePasse();
        return transaction.execute(t -> {
            UUID idAuteur = utilisateurs.idActif(auteur);
            UUID id = inserer(valide, temporaire);
            journal.enregistrer(Evenement.reussite("UTILISATEUR_CREE", "utilisateur", id,
                    Map.of("email", valide.email(), "role", valide.role()), idAuteur));
            return new CompteCree(id, valide.email(), valide.role(), temporaire);
        });
    }

    private NouveauCompte valider(NouveauCompte d) {
        String email = ErreurMetier.exigerTexte(d.email(), "email").toLowerCase();
        if (!email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            throw ErreurMetier.demandeInvalide("Email invalide : " + d.email());
        }
        String role = roleConnu(d.role());
        String compteKobo = texteOuNull(d.compteKobo());
        if ("ENQUETEUR".equals(role) && compteKobo == null) {
            throw ErreurMetier.demandeInvalide("Un enquêteur doit avoir son identifiant KoboCollect");
        }
        return new NouveauCompte(ErreurMetier.exigerTexte(d.nom(), "nom"), texteOuNull(d.prenom()), email, role, compteKobo);
    }

    private UUID inserer(NouveauCompte c, String motDePasseTemporaire) {
        try {
            return jdbc.queryForObject("""
                    INSERT INTO phaos.utilisateur (nom, prenom, email, nom_utilisateur_kobo, mot_de_passe_hash,
                                                   doit_changer_mdp, id_role_global)
                    VALUES (?, ?, ?, ?, ?, ?, (SELECT id_role FROM phaos.role WHERE code_role = ?))
                    RETURNING id_utilisateur""", UUID.class,
                    c.nom(), c.prenom(), c.email(), c.compteKobo(), hacherOuNull(motDePasseTemporaire),
                    motDePasseTemporaire != null, c.role());
        } catch (DuplicateKeyException e) {
            throw ErreurMetier.conflit("Email ou identifiant Kobo déjà utilisé");
        }
    }

    // ------------------------------------------------------------------ modifier

    public CompteModifie modifier(UUID id, ModificationCompte demande, String auteur) {
        return transaction.execute(t -> {
            UUID idAuteur = utilisateurs.idActif(auteur);
            CompteLu actuel = verrouiller(id);
            String role = demande.role() == null || demande.role().isBlank() ? exigerRoleExistant(actuel) : roleConnu(demande.role());
            String statut = statutConnu(demande.statut() == null || demande.statut().isBlank() ? actuel.statut() : demande.statut());
            String compteKobo = demande.compteKobo() == null ? actuel.compteKobo() : texteOuNull(demande.compteKobo());
            protegerDernierAdministrateur(actuel, role, statut);
            mettreAJour(id, role, statut, compteKobo);
            journal.enregistrer(Evenement.reussite("UTILISATEUR_MODIFIE", "utilisateur", id,
                    Map.of("role", role, "statut", statut), idAuteur));
            return new CompteModifie(id, role, statut);
        });
    }

    private void protegerDernierAdministrateur(CompteLu actuel, String nouveauRole, String nouveauStatut) {
        boolean etaitAdministrateurActif = "ADMIN".equals(actuel.role()) && "actif".equals(actuel.statut());
        boolean resteAdministrateurActif = "ADMIN".equals(nouveauRole) && "actif".equals(nouveauStatut);
        if (etaitAdministrateurActif && !resteAdministrateurActif && administrateursActifs() <= 1) {
            throw ErreurMetier.conflit(
                    "Impossible : c'est le dernier administrateur actif. Nommer d'abord un autre administrateur.");
        }
    }

    private void mettreAJour(UUID id, String role, String statut, String compteKobo) {
        try {
            jdbc.update("""
                    UPDATE phaos.utilisateur SET statut = ?, nom_utilisateur_kobo = ?,
                           id_role_global = (SELECT id_role FROM phaos.role WHERE code_role = ?)
                    WHERE id_utilisateur = ?""", statut, compteKobo, role, id);
        } catch (DuplicateKeyException e) {
            throw ErreurMetier.conflit("Identifiant Kobo déjà utilisé par un autre compte");
        }
    }

    // ------------------------------------------------------------------ réinitialiser

    public MotDePasseReinitialise reinitialiser(UUID id, String auteur) {
        return transaction.execute(t -> {
            UUID idAuteur = utilisateurs.idActif(auteur);
            CompteLu compte = verrouiller(id);
            if ("ENQUETEUR".equals(compte.role())) {
                throw ErreurMetier.demandeInvalide("Un enquêteur n'a pas de mot de passe PHAOS FIELD");
            }
            String temporaire = genererMotDePasse();
            jdbc.update("UPDATE phaos.utilisateur SET mot_de_passe_hash = ?, doit_changer_mdp = true WHERE id_utilisateur = ?",
                    encodeur.encode(temporaire), id);
            journal.enregistrer(Evenement.reussite("MOT_DE_PASSE_REINITIALISE", "utilisateur", id,
                    Map.of("email", compte.email()), idAuteur));
            return new MotDePasseReinitialise(id, compte.email(), temporaire);
        });
    }

    // ------------------------------------------------------------------ envoyer les identifiants par email

    /**
     * Envoie par email les identifiants d'un compte dont le mot de passe est encore temporaire.
     * Volontairement hors transaction : l'appel SMTP est lent et ne doit pas garder de verrou en base.
     */
    public IdentifiantsEnvoyes envoyerIdentifiants(UUID id, String motDePasseTemporaire, String auteur) {
        UUID idAuteur = utilisateurs.idActif(auteur);
        CompteATransmettre compte = lireCompteATransmettre(id);
        exigerMotDePasseTemporaireEncoreValide(compte, motDePasseTemporaire);
        envoyerEmailIdentifiants(compte, motDePasseTemporaire);
        journal.enregistrer(Evenement.reussite("IDENTIFIANTS_ENVOYES", "utilisateur", id,
                Map.of("email", compte.email()), idAuteur));
        return new IdentifiantsEnvoyes(id, compte.email());
    }

    private CompteATransmettre lireCompteATransmettre(UUID id) {
        List<CompteATransmettre> comptes = jdbc.query("""
                SELECT nom, prenom, email, mot_de_passe_hash, doit_changer_mdp
                FROM phaos.utilisateur WHERE id_utilisateur = ?""",
                (rs, i) -> new CompteATransmettre(nomComplet(rs.getString("nom"), rs.getString("prenom")),
                        rs.getString("email"), rs.getString("mot_de_passe_hash"), rs.getBoolean("doit_changer_mdp")),
                id);
        return comptes.stream().findFirst()
                .orElseThrow(() -> ErreurMetier.introuvable("Utilisateur introuvable : " + id));
    }

    private void exigerMotDePasseTemporaireEncoreValide(CompteATransmettre compte, String motDePasse) {
        boolean encoreValide = compte.hashMotDePasse() != null
                && compte.doitChangerMotDePasse()
                && texteOuNull(motDePasse) != null
                && encodeur.matches(motDePasse, compte.hashMotDePasse());
        if (!encoreValide) {
            throw ErreurMetier.conflit("Ce mot de passe temporaire n'est plus valide pour ce compte : réinitialisez-le");
        }
    }

    private void envoyerEmailIdentifiants(CompteATransmettre compte, String motDePasse) {
        try {
            emails.envoyer(ModeleEmailIdentifiants.construire(compte.nomComplet(), compte.email(), motDePasse));
        } catch (EnvoiEmailException e) {
            throw ErreurMetier.serviceExterneIndisponible("L'email n'a pas pu être envoyé à " + compte.email()
                    + ". Transmettez le mot de passe par un autre canal ou vérifiez la configuration email.");
        }
    }

    private static String nomComplet(String nom, String prenom) {
        return (nom + " " + (prenom == null ? "" : prenom)).trim();
    }

    // ------------------------------------------------------------------ outils

    private CompteLu verrouiller(UUID id) {
        List<CompteLu> l = jdbc.query("""
                SELECT u.email, u.statut, u.nom_utilisateur_kobo, r.code_role
                FROM phaos.utilisateur u LEFT JOIN phaos.role r ON r.id_role = u.id_role_global
                WHERE u.id_utilisateur = ? FOR UPDATE OF u""",
                (rs, i) -> new CompteLu(rs.getString("email"), rs.getString("statut"),
                        rs.getString("nom_utilisateur_kobo"), rs.getString("code_role")), id);
        return l.stream().findFirst()
                .orElseThrow(() -> ErreurMetier.introuvable("Utilisateur introuvable : " + id));
    }

    private int administrateursActifs() {
        Integer n = jdbc.queryForObject("""
                SELECT count(*) FROM phaos.utilisateur u JOIN phaos.role r ON r.id_role = u.id_role_global
                WHERE r.code_role = 'ADMIN' AND u.statut = 'actif' AND u.mot_de_passe_hash IS NOT NULL""", Integer.class);
        return n == null ? 0 : n;
    }

    private static String exigerRoleExistant(CompteLu compte) {
        return Optional.ofNullable(compte.role()).orElseThrow(() ->
                ErreurMetier.demandeInvalide("Ce compte n'a pas encore de rôle : le champ « role » est obligatoire"));
    }

    private static String roleConnu(String role) {
        String code = ErreurMetier.exigerTexte(role, "role").toUpperCase();
        if (!ROLES.contains(code)) {
            throw ErreurMetier.demandeInvalide("Rôle inconnu : " + role + ". Rôles possibles : " + ROLES);
        }
        return code;
    }

    private static String statutConnu(String statut) {
        String s = statut.trim();
        if (!STATUTS.contains(s)) {
            throw ErreurMetier.demandeInvalide("Statut inconnu : " + statut + ". Valeurs possibles : " + STATUTS);
        }
        return s;
    }

    private String hacherOuNull(String motDePasse) {
        return motDePasse == null ? null : encodeur.encode(motDePasse);
    }

    /** Mot de passe temporaire sans caractères ambigus (0/O, 1/l/I). */
    static String genererMotDePasse() {
        StringBuilder sb = new StringBuilder(LONGUEUR_MOT_DE_PASSE_TEMPORAIRE);
        for (int i = 0; i < LONGUEUR_MOT_DE_PASSE_TEMPORAIRE; i++) {
            sb.append(ALPHABET_SANS_AMBIGUITE.charAt(HASARD.nextInt(ALPHABET_SANS_AMBIGUITE.length())));
        }
        return sb.toString();
    }

    private static String texteOuNull(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }
}