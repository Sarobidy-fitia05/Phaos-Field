package mg.phaos.field.importation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import mg.phaos.field.controle.ControleService;
import mg.phaos.field.kobo.KoboClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClientException;

/**
 * Import des soumissions Kobo dans la base PHAOS FIELD.
 * <ul>
 *   <li>RG-01 : le JSON reçu est enregistré tel quel dans donnees_brutes (JSONB).</li>
 *   <li>RG-02 : une soumission déjà connue (même instance_id) n'est jamais importée deux fois : relancer l'import est sans risque.</li>
 *   <li>Chaque soumission est enregistrée dans sa propre transaction : une soumission en erreur n'empêche pas les autres.</li>
 *   <li>Chaque import laisse une ligne dans import_kobo et dans journal_audit.</li>
 * </ul>
 */
@Service
public class ImportKoboService {

    private static final Logger log = LoggerFactory.getLogger(ImportKoboService.class);
    private static final DateTimeFormatter FORMAT_KOBO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final KoboClient kobo;
    private final ObjectMapper json;
    private final ControleService controles;

    public ImportKoboService(JdbcTemplate jdbc, TransactionTemplate tx, KoboClient kobo, ObjectMapper json,
                             ControleService controles) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.kobo = kobo;
        this.json = json;
        this.controles = controles;
    }

    /** Formulaire absent de la table phaos.formulaire. */
    public static class FormulaireInconnuException extends RuntimeException {
        public FormulaireInconnuException(String uid) {
            super("Formulaire " + uid + " absent de phaos.formulaire : l'enregistrer d'abord (script de données pilote)");
        }
    }

    public record Rejet(String instanceId, Long idKobo, String motif) {}

    public record ResultatImport(UUID idImport, String formulaire, String mode, String depuis, String statut,
                                 int recues, int nouvelles, int doublons, int rejetees,
                                 List<Rejet> rejets, int controlees, String message) {}

    /**
     * @param uidFormulaire uid de l'asset Kobo (ex. aG2X4e66sQZQC7LHNijRSg)
     * @param complet       true : relit toutes les soumissions ; false : seulement depuis la dernière reçue
     * @param mode          'manuel', 'planifie' ou 'rest_service' (colonne import_kobo.mode)
     */
    public synchronized ResultatImport importer(String uidFormulaire, boolean complet, String mode) {
        UUID idFormulaire = idOuNull("SELECT id_formulaire FROM phaos.formulaire WHERE uid_asset_kobo = ?", uidFormulaire);
        if (idFormulaire == null) {
            throw new FormulaireInconnuException(uidFormulaire);
        }

        String depuis = null;
        if (!complet) {
            OffsetDateTime derniere = jdbc.queryForObject("""
                    SELECT max(s.date_soumission_kobo) FROM phaos.soumission s
                    JOIN phaos.version_formulaire v ON v.id_version = s.id_version
                    WHERE v.id_formulaire = ?""", OffsetDateTime.class, idFormulaire);
            if (derniere != null) {
                depuis = derniere.withOffsetSameInstant(ZoneOffset.UTC).format(FORMAT_KOBO);
            }
        }

        UUID idImport = jdbc.queryForObject(
                "INSERT INTO phaos.import_kobo (mode) VALUES (?) RETURNING id_import", UUID.class, mode);

        List<JsonNode> recues;
        try {
            recues = kobo.soumissions(uidFormulaire, depuis);
        } catch (RestClientException e) {
            String msg = "Lecture Kobo impossible : " + e.getClass().getSimpleName();
            log.warn("Import {} : {}", idImport, msg);
            terminer(idImport, "echec", 0, 0, 0, msg);
            journaliser(idImport, "echec", Map.of("formulaire", uidFormulaire, "erreur", msg));
            return new ResultatImport(idImport, uidFormulaire, mode, depuis, "echec", 0, 0, 0, 0, List.of(), 0, msg);
        }

        int nouvelles = 0, doublons = 0;
        List<Rejet> rejets = new ArrayList<>();
        for (JsonNode brut : recues) {
            SoumissionKobo s = SoumissionKobo.depuis(brut);
            try {
                String issue = tx.execute(statut -> enregistrer(s, brut, idImport, idFormulaire));
                if ("nouvelle".equals(issue)) {
                    nouvelles++;
                } else if ("doublon".equals(issue)) {
                    doublons++;
                } else {
                    rejets.add(new Rejet(s.instanceId(), s.idKobo(), issue));
                }
            } catch (DataAccessException e) {
                String cause = e.getMostSpecificCause().getMessage();
                rejets.add(new Rejet(s.instanceId(), s.idKobo(), "Refus de la base : " + cause));
            }
        }

        String message = rejets.isEmpty() ? null : rejets.size() + " soumission(s) non importée(s) : "
                + String.join(" | ", rejets.stream().limit(10).map(r -> "_id " + r.idKobo() + " : " + r.motif()).toList());
        terminer(idImport, "succes", recues.size(), nouvelles, doublons, message);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("formulaire", uidFormulaire);
        details.put("depuis", depuis);
        details.put("recues", recues.size());
        details.put("nouvelles", nouvelles);
        details.put("doublons", doublons);
        details.put("rejetees", rejets.size());
        journaliser(idImport, "succes", details);
        log.info("Import {} : {} reçues, {} nouvelles, {} doublons, {} rejetées",
                idImport, recues.size(), nouvelles, doublons, rejets.size());

        // Process P1, étapes 6 et 7 : contrôle automatique des soumissions encore « collecte ».
        int controlees = 0;
        try {
            controlees = controles.controlerEnAttente().size();
        } catch (Exception e) {
            log.warn("Contrôle automatique après l'import {} impossible : {}", idImport, e.getMessage());
        }

        return new ResultatImport(idImport, uidFormulaire, mode, depuis, "succes",
                recues.size(), nouvelles, doublons, rejets.size(), rejets, controlees, message);
    }

    /** Enregistre une soumission. Renvoie "nouvelle", "doublon" ou le motif du rejet. */
    private String enregistrer(SoumissionKobo s, JsonNode brut, UUID idImport, UUID idFormulaire) {
        if (s.instanceId() == null) {
            return "meta/instanceID absent";
        }
        if (idOuNull("SELECT id_soumission FROM phaos.soumission WHERE instance_id = ?", s.instanceId()) != null) {
            return "doublon";   // RG-02
        }
        if (s.dateSoumissionKobo() == null) {
            return "_submission_time absent";
        }

        UUID idVersion = version(s.versionKobo(), idFormulaire);
        if (idVersion == null) {
            return "__version__ absent";
        }
        if (s.codeMission() == null) {
            return "code_mission absent (la soumission ne vient pas du formulaire pilote ?)";
        }
        UUID idMission = idOuNull("SELECT id_mission FROM phaos.mission WHERE code_mission = ?", s.codeMission());
        if (idMission == null) {
            return "mission inconnue : " + s.codeMission();
        }
        if (s.codeSite() == null) {
            return "code_site absent";
        }
        UUID idSite = idOuNull("SELECT id_site FROM phaos.site WHERE code_site = ?", s.codeSite());
        if (idSite == null) {
            return "site inconnu : " + s.codeSite();
        }
        if (s.compteKobo() == null) {
            return "compte Kobo de l'enquêteur absent (_submitted_by)";
        }
        UUID idEnqueteur = idOuNull(
                "SELECT id_utilisateur FROM phaos.utilisateur WHERE nom_utilisateur_kobo = ?", s.compteKobo());
        if (idEnqueteur == null) {
            return "enquêteur inconnu : compte Kobo " + s.compteKobo();
        }

        String reference = jdbc.queryForObject(
                "SELECT 'SOU-' || lpad((count(*) + 1)::text, 6, '0') FROM phaos.soumission", String.class);

        UUID idSoumission = jdbc.queryForObject("""
                INSERT INTO phaos.soumission (instance_id, id_kobo, reference, date_debut_saisie, date_fin_saisie,
                    date_soumission_kobo, latitude, longitude, precision_gps, identifiant_appareil, donnees_brutes,
                    statut, id_version, id_mission, id_site, id_enqueteur, id_import)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, 'collecte', ?, ?, ?, ?, ?)
                RETURNING id_soumission""", UUID.class,
                s.instanceId(), s.idKobo(), reference, s.debutSaisie(), s.finSaisie(), s.dateSoumissionKobo(),
                s.latitude(), s.longitude(), s.precisionGps(), s.identifiantAppareil(), brut.toString(),
                idVersion, idMission, idSite, idEnqueteur, idImport);

        for (SoumissionKobo.Piece p : s.pieces()) {
            jdbc.update("""
                    INSERT INTO phaos.media (champ, nom_fichier, type_mime, url_kobo, id_soumission)
                    VALUES (?, ?, ?, ?, ?) ON CONFLICT (id_soumission, nom_fichier) DO NOTHING""",
                    tronquer(p.champ(), 100), tronquer(p.nomFichier(), 255), tronquer(p.typeMime(), 100),
                    p.urlKobo(), idSoumission);
        }

        jdbc.update("""
                INSERT INTO phaos.historique_statut (ancien_statut, nouveau_statut, commentaire, id_soumission)
                VALUES (NULL, 'collecte', ?, ?)""", "Reçue depuis Kobo (import " + idImport + ")", idSoumission);
        return "nouvelle";
    }

    /** Version du formulaire : retrouvée par __version__, ou créée automatiquement à la première soumission. */
    private UUID version(String versionKobo, UUID idFormulaire) {
        if (versionKobo == null) {
            return null;
        }
        UUID id = idOuNull("SELECT id_version FROM phaos.version_formulaire WHERE uid_version_kobo = ?", versionKobo);
        if (id != null) {
            return id;
        }
        jdbc.update("""
                INSERT INTO phaos.version_formulaire (numero_version, uid_version_kobo, statut, note_modification, id_formulaire)
                VALUES (?, ?, 'active', 'Créée automatiquement à l''import Kobo', ?)
                ON CONFLICT DO NOTHING""",
                tronquer("K-" + versionKobo, 20), versionKobo, idFormulaire);
        return idOuNull("SELECT id_version FROM phaos.version_formulaire WHERE uid_version_kobo = ?", versionKobo);
    }

    private void terminer(UUID idImport, String statut, int recues, int nouvelles, int doublons, String message) {
        jdbc.update("""
                UPDATE phaos.import_kobo SET date_fin = now(), statut = ?, nb_recues = ?, nb_nouvelles = ?,
                    nb_doublons = ?, message_erreur = ? WHERE id_import = ?""",
                statut, recues, nouvelles, doublons, message, idImport);
    }

    private void journaliser(UUID idImport, String resultat, Map<String, Object> details) {
        try {
            jdbc.update("""
                    INSERT INTO phaos.journal_audit (action, type_entite, id_entite, resultat, details)
                    VALUES ('IMPORT_KOBO', 'import_kobo', ?, ?, ?::jsonb)""",
                    idImport, resultat, json.writeValueAsString(details));
        } catch (Exception e) {
            log.warn("Journal d'audit non écrit pour l'import {} : {}", idImport, e.getMessage());
        }
    }

    private UUID idOuNull(String sql, Object valeur) {
        try {
            return jdbc.queryForObject(sql, UUID.class, valeur);
        } catch (EmptyResultDataAccessException e) {
            return null;
        }
    }

    private static String tronquer(String v, int max) {
        return v == null || v.length() <= max ? v : v.substring(0, max);
    }

    /** Derniers imports, du plus récent au plus ancien (écran de suivi des synchronisations). */
    public List<Map<String, Object>> derniersImports(int limite) {
        return jdbc.queryForList("""
                SELECT id_import, mode, date_debut, date_fin, statut, nb_recues, nb_nouvelles, nb_doublons, message_erreur
                FROM phaos.import_kobo ORDER BY date_debut DESC LIMIT ?""", Math.max(1, Math.min(limite, 100)));
    }

    /** Dernier import, pour l'écran de supervision (état de la dernière synchronisation). */
    public Map<String, Object> dernierImport() {
        List<Map<String, Object>> l = jdbc.queryForList("""
                SELECT id_import, mode, date_debut, date_fin, statut, nb_recues, nb_nouvelles, nb_doublons, message_erreur
                FROM phaos.import_kobo ORDER BY date_debut DESC LIMIT 1""");
        return l.isEmpty() ? Map.of("message", "Aucun import pour l'instant") : l.get(0);
    }
}
