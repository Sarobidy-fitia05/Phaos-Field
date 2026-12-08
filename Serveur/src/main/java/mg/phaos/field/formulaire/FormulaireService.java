package mg.phaos.field.formulaire;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import mg.phaos.field.commun.ErreurMetier;
import mg.phaos.field.commun.JournalAudit;
import mg.phaos.field.commun.JournalAudit.Evenement;
import mg.phaos.field.commun.Utilisateurs;
import mg.phaos.field.kobo.KoboClient;
import mg.phaos.field.kobo.KoboFormulaire;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Formulaires Kobo connus de PHAOS FIELD (process P4) : on enregistre un formulaire déjà conçu et déployé dans Kobo,
 * puis sa version déployée peut être affectée à une mission. Le formulaire lui-même se conçoit dans Kobo (XLSForm).
 */
@Service
public class FormulaireService {

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final KoboClient kobo;
    private final JournalAudit journal;
    private final Utilisateurs utilisateurs;

    public FormulaireService(JdbcTemplate jdbc, TransactionTemplate transaction, KoboClient kobo,
                             JournalAudit journal, Utilisateurs utilisateurs) {
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.kobo = kobo;
        this.journal = journal;
        this.utilisateurs = utilisateurs;
    }

    public record NouveauFormulaire(String uid, String code, String titre, String typeMission) {}

    public record FormulaireEnregistre(UUID id, String code, String uid, String versionDeployee) {}

    public List<Map<String, Object>> liste() {
        return jdbc.queryForList("""
                SELECT f.id_formulaire AS id, f.code_formulaire AS code, f.titre, f.type_mission, f.uid_asset_kobo AS uid,
                       (SELECT count(*) FROM phaos.version_formulaire v WHERE v.id_formulaire = f.id_formulaire) AS versions,
                       (SELECT count(*) FROM phaos.soumission s JOIN phaos.version_formulaire v ON v.id_version = s.id_version
                         WHERE v.id_formulaire = f.id_formulaire) AS soumissions
                FROM phaos.formulaire f ORDER BY f.code_formulaire""");
    }

    public FormulaireEnregistre enregistrer(NouveauFormulaire demande, String auteur) {
        String uid = ErreurMetier.exigerTexte(demande.uid(), "uid");
        String code = ErreurMetier.exigerTexte(demande.code(), "code");
        String titre = ErreurMetier.exigerTexte(demande.titre(), "titre");
        KoboFormulaire dansKobo = formulaireKobo(uid);
        return transaction.execute(t -> {
            UUID idAuteur = utilisateurs.idActif(auteur);
            UUID id = inserer(code, titre, demande.typeMission(), uid);
            if (dansKobo.versionDeployee() != null) {
                versionConnue(id, dansKobo.versionDeployee());
            }
            journal.enregistrer(Evenement.reussite("FORMULAIRE_ENREGISTRE", "formulaire", id,
                    Map.of("code", code, "uid", uid), idAuteur));
            return new FormulaireEnregistre(id, code, uid, dansKobo.versionDeployee());
        });
    }

    /**
     * Version à affecter à une mission : la version déployée dans Kobo (créée en base si besoin) ;
     * si Kobo ne répond pas, la dernière version déjà connue.
     */
    public UUID versionAAffecter(String codeFormulaire) {
        Map<String, Object> f = jdbc.queryForList(
                "SELECT id_formulaire, uid_asset_kobo FROM phaos.formulaire WHERE code_formulaire = ?", codeFormulaire)
                .stream().findFirst()
                .orElseThrow(() -> ErreurMetier.introuvable("Formulaire inconnu : " + codeFormulaire));
        UUID idFormulaire = (UUID) f.get("id_formulaire");
        return versionDeployeeDansKobo((String) f.get("uid_asset_kobo"))
                .map(uidVersion -> versionConnue(idFormulaire, uidVersion))
                .or(() -> derniereVersionConnue(idFormulaire))
                .orElseThrow(() -> ErreurMetier.conflit("Aucune version connue du formulaire " + codeFormulaire
                        + " : vérifier qu'il est déployé dans Kobo"));
    }

    // ------------------------------------------------------------------ outils

    private KoboFormulaire formulaireKobo(String uid) {
        return kobo.formulaires().stream().filter(f -> f.uid().equals(uid)).findFirst()
                .orElseThrow(() -> ErreurMetier.demandeInvalide(
                        "Formulaire " + uid + " introuvable dans Kobo pour le compte configuré (KOBO_TOKEN)"));
    }

    private Optional<String> versionDeployeeDansKobo(String uid) {
        try {
            return kobo.formulaires().stream().filter(f -> f.uid().equals(uid)).findFirst()
                    .map(KoboFormulaire::versionDeployee);
        } catch (RuntimeException koboInjoignable) {
            return Optional.empty();
        }
    }

    private UUID inserer(String code, String titre, String typeMission, String uid) {
        try {
            return jdbc.queryForObject("""
                    INSERT INTO phaos.formulaire (code_formulaire, titre, type_mission, uid_asset_kobo)
                    VALUES (?, ?, ?, ?) RETURNING id_formulaire""", UUID.class,
                    code, titre, typeMission == null || typeMission.isBlank() ? null : typeMission.trim(), uid);
        } catch (DuplicateKeyException e) {
            throw ErreurMetier.conflit("Ce formulaire (code ou uid) est déjà enregistré");
        }
    }

    /** Identifiant de la version (créée si elle n'existe pas encore, comme le fait l'import). */
    private UUID versionConnue(UUID idFormulaire, String uidVersion) {
        jdbc.update("""
                INSERT INTO phaos.version_formulaire (numero_version, uid_version_kobo, statut, note_modification,
                                                      date_publication, id_formulaire)
                VALUES (?, ?, 'active', 'Version déployée lue dans Kobo', now(), ?) ON CONFLICT DO NOTHING""",
                tronquer("K-" + uidVersion, 20), uidVersion, idFormulaire);
        return jdbc.queryForObject("SELECT id_version FROM phaos.version_formulaire WHERE uid_version_kobo = ?",
                UUID.class, uidVersion);
    }

    private Optional<UUID> derniereVersionConnue(UUID idFormulaire) {
        return jdbc.queryForList("""
                SELECT id_version FROM phaos.version_formulaire WHERE id_formulaire = ?
                ORDER BY date_publication DESC NULLS LAST LIMIT 1""", UUID.class, idFormulaire).stream().findFirst();
    }

    private static String tronquer(String v, int max) {
        return v.length() <= max ? v : v.substring(0, max);
    }
}
