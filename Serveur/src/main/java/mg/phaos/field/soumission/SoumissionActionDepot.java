package mg.phaos.field.soumission;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Accès à la base pour les actions du superviseur : uniquement du SQL, aucune règle de gestion.
 * Les règles (qui a le droit, dans quel ordre) sont dans {@link SoumissionActionService}.
 */
@Repository
public class SoumissionActionDepot {

    private final JdbcTemplate jdbc;

    public SoumissionActionDepot(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Soumission lue et verrouillée pour la durée de la transaction (deux superviseurs ne la modifient pas en même temps). */
    public record SoumissionVerrouillee(UUID id, String reference, String statut, Long idKobo, String uidFormulaire) {}

    public record AnomalieLue(UUID id, UUID idSoumission, String statut, String codeRegle) {}

    public record NouvelleCorrection(String champ, String valeurAvant, String valeurApres, String motif,
                                     UUID idSoumission, UUID idAuteur, UUID idAnomalie) {}

    public Optional<SoumissionVerrouillee> verrouiller(UUID idSoumission) {
        List<SoumissionVerrouillee> l = jdbc.query("""
                SELECT s.id_soumission, s.reference, s.statut, s.id_kobo, f.uid_asset_kobo
                FROM phaos.soumission s
                JOIN phaos.version_formulaire v ON v.id_version = s.id_version
                JOIN phaos.formulaire f ON f.id_formulaire = v.id_formulaire
                WHERE s.id_soumission = ? FOR UPDATE OF s""",
                (rs, i) -> new SoumissionVerrouillee(rs.getObject("id_soumission", UUID.class), rs.getString("reference"),
                        rs.getString("statut"), (Long) rs.getObject("id_kobo"), rs.getString("uid_asset_kobo")),
                idSoumission);
        return l.stream().findFirst();
    }

    public boolean champExiste(UUID idSoumission, String champ) {
        Boolean existe = jdbc.queryForObject(
                "SELECT jsonb_exists(donnees_brutes, ?) FROM phaos.soumission WHERE id_soumission = ?",
                Boolean.class, champ, idSoumission);
        return Boolean.TRUE.equals(existe);
    }

    /** Dernière valeur corrigée du champ, sinon la valeur reçue de Kobo. */
    public String valeurActuelle(UUID idSoumission, String champ) {
        return jdbc.queryForObject("""
                SELECT coalesce(
                  (SELECT valeur_apres #>> '{}' FROM phaos.correction
                    WHERE id_soumission = ? AND champ = ? ORDER BY date_correction DESC LIMIT 1),
                  (SELECT donnees_brutes ->> ? FROM phaos.soumission WHERE id_soumission = ?))""",
                String.class, idSoumission, champ, champ, idSoumission);
    }

    public UUID enregistrerCorrection(NouvelleCorrection c) {
        return jdbc.queryForObject("""
                INSERT INTO phaos.correction (champ, valeur_avant, valeur_apres, motif, source,
                                              id_soumission, id_auteur, id_anomalie)
                VALUES (?, to_jsonb(?::text), to_jsonb(?::text), ?, 'superviseur', ?, ?, ?)
                RETURNING id_correction""", UUID.class,
                c.champ(), c.valeurAvant(), c.valeurApres(), c.motif(), c.idSoumission(), c.idAuteur(), c.idAnomalie());
    }

    public Optional<AnomalieLue> anomalie(UUID idAnomalie) {
        List<AnomalieLue> l = jdbc.query("""
                SELECT a.id_anomalie, c.id_soumission, a.statut, r.code_regle
                FROM phaos.anomalie a JOIN phaos.controle c ON c.id_controle = a.id_controle
                JOIN phaos.regle_controle r ON r.id_regle = a.id_regle
                WHERE a.id_anomalie = ?""",
                (rs, i) -> new AnomalieLue(rs.getObject("id_anomalie", UUID.class),
                        rs.getObject("id_soumission", UUID.class), rs.getString("statut"), rs.getString("code_regle")),
                idAnomalie);
        return l.stream().findFirst();
    }

    /** @param nouveauStatut « resolue » ou « ignoree » */
    public void clore(UUID idAnomalie, String nouveauStatut) {
        jdbc.update("UPDATE phaos.anomalie SET statut = ?, date_resolution = now() WHERE id_anomalie = ?",
                nouveauStatut, idAnomalie);
    }

    public int anomaliesOuvertes(UUID idSoumission) {
        Integer n = jdbc.queryForObject("""
                SELECT count(*) FROM phaos.anomalie a JOIN phaos.controle c ON c.id_controle = a.id_controle
                WHERE c.id_soumission = ? AND a.statut = 'ouverte'""", Integer.class, idSoumission);
        return n == null ? 0 : n;
    }

    /** Change le statut et l'inscrit dans l'historique. Les triggers RG-05 et de verrouillage s'appliquent. */
    public void changerStatut(UUID idSoumission, String ancien, String nouveau, String commentaire, UUID idAuteur) {
        jdbc.update("UPDATE phaos.soumission SET statut = ? WHERE id_soumission = ?", nouveau, idSoumission);
        ajouterHistorique(idSoumission, ancien, nouveau, commentaire, idAuteur);
    }

    /** Ligne d'historique sans changement de statut (par exemple le traitement d'une anomalie). */
    public void ajouterHistorique(UUID idSoumission, String ancien, String nouveau, String commentaire, UUID idAuteur) {
        jdbc.update("""
                INSERT INTO phaos.historique_statut (ancien_statut, nouveau_statut, commentaire, id_soumission, id_utilisateur)
                VALUES (?, ?, ?, ?, ?)""", ancien, nouveau, commentaire, idSoumission, idAuteur);
    }
}
