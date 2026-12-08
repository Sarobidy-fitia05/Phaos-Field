package mg.phaos.field.export;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import mg.phaos.field.commun.JournalAudit;
import mg.phaos.field.commun.JournalAudit.Evenement;
import mg.phaos.field.commun.Utilisateurs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Process P3 : export (CSV ou JSON) des soumissions VALIDÉES uniquement, avec la valeur corrigée quand elle existe.
 * Chaque export est enregistré (export_donnees + exporter) : on sait qui a exporté quoi et quand.
 * La mise en forme du fichier est dans {@link FormatCsv} (fonctions pures).
 */
@Service
public class ExportService {

    private static final Logger log = LoggerFactory.getLogger(ExportService.class);
    private static final ZoneId MADAGASCAR = ZoneId.of("Indian/Antananarivo");
    private static final DateTimeFormatter DATE_CELLULE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter DATE_FICHIER = DateTimeFormatter.ofPattern("yyyyMMdd_HHmm");

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final ObjectMapper json;
    private final JournalAudit journal;
    private final Utilisateurs utilisateurs;

    public ExportService(JdbcTemplate jdbc, TransactionTemplate transaction, ObjectMapper json,
                         JournalAudit journal, Utilisateurs utilisateurs) {
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.json = json;
        this.journal = journal;
        this.utilisateurs = utilisateurs;
    }

    /** Filtres de l'export ; un filtre vide n'est pas appliqué. Immuable. */
    public record Perimetre(String mission, String site) {
        public Perimetre {
            mission = mission == null || mission.isBlank() ? null : mission.trim();
            site = site == null || site.isBlank() ? null : site.trim();
        }
    }

    /** Formats proposés : CSV pour Excel, JSON pour un autre logiciel (par exemple PHAOS TRACE). */
    public enum FormatExport {
        CSV("csv", "text/csv"),
        JSON("json", "application/json");

        final String extension;
        final String typeMime;

        FormatExport(String extension, String typeMime) {
            this.extension = extension;
            this.typeMime = typeMime;
        }

        public String typeMime() {
            return typeMime;
        }
    }

    public record FichierExport(String nom, String contenu, int lignes, FormatExport format) {}

    /** Une soumission validée lue en base, avant mise en forme. */
    private record SoumissionValidee(UUID id, LigneExport ligne) {}

    public FichierExport exporter(Perimetre perimetre, FormatExport format, String auteur) {
        return transaction.execute(t -> {
            UUID idAuteur = utilisateurs.idActif(auteur);
            List<SoumissionValidee> validees = lireValidees(perimetre);
            String nomFichier = nomFichier(perimetre, format);
            UUID idExport = enregistrerExport(perimetre, format, validees, nomFichier, idAuteur);
            journal.enregistrer(Evenement.reussite("EXPORT", "export_donnees", idExport,
                    Map.of("lignes", validees.size(), "format", format.extension), idAuteur));
            List<LigneExport> lignes = validees.stream().map(SoumissionValidee::ligne).toList();
            return new FichierExport(nomFichier, contenu(lignes, format), validees.size(), format);
        });
    }

    private String contenu(List<LigneExport> lignes, FormatExport format) {
        if (format == FormatExport.CSV) {
            return FormatCsv.construire(lignes);
        }
        try {
            return json.writerWithDefaultPrettyPrinter().writeValueAsString(lignes);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Mise en forme JSON impossible", e);
        }
    }

    public List<Map<String, Object>> exports() {
        return jdbc.queryForList("""
                SELECT x.id_export AS id, x.date_export, x.format, x.filtres::text AS filtres, x.nb_enregistrements,
                       x.chemin_fichier AS fichier, coalesce(u.prenom || ' ' || u.nom, u.nom) AS demandeur
                FROM phaos.export_donnees x JOIN phaos.utilisateur u ON u.id_utilisateur = x.id_demandeur
                ORDER BY x.date_export DESC LIMIT 50""");
    }

    // ------------------------------------------------------------------ lecture

    private List<SoumissionValidee> lireValidees(Perimetre p) {
        StringBuilder where = new StringBuilder(" WHERE s.statut = 'valide'");
        List<Object> parametres = new ArrayList<>();
        if (p.mission() != null) {
            where.append(" AND m.code_mission = ?");
            parametres.add(p.mission());
        }
        if (p.site() != null) {
            where.append(" AND si.code_site = ?");
            parametres.add(p.site());
        }
        return jdbc.query("""
                SELECT s.id_soumission, s.reference, m.code_mission, si.code_site, u.code_unite,
                       coalesce(e.nom_utilisateur_kobo, e.nom) AS enqueteur, v.numero_version,
                       s.date_fin_saisie, s.latitude, s.longitude, s.precision_gps,
                       s.donnees_brutes::text AS donnees
                FROM phaos.soumission s
                JOIN phaos.mission m ON m.id_mission = s.id_mission
                JOIN phaos.site si ON si.id_site = s.id_site
                LEFT JOIN phaos.unite_observee u ON u.id_unite = s.id_unite
                JOIN phaos.version_formulaire v ON v.id_version = s.id_version
                JOIN phaos.utilisateur e ON e.id_utilisateur = s.id_enqueteur
                """ + where + " ORDER BY s.reference",
                (rs, i) -> {
                    UUID id = rs.getObject("id_soumission", UUID.class);
                    LigneExport ligne = new LigneExport(rs.getString("reference"), rs.getString("code_mission"),
                            rs.getString("code_site"), rs.getString("code_unite"), rs.getString("enqueteur"),
                            rs.getString("numero_version"),
                            dateMadagascar(rs.getObject("date_fin_saisie", OffsetDateTime.class)),
                            rs.getString("latitude"), rs.getString("longitude"), rs.getString("precision_gps"),
                            reponses(id, rs.getString("donnees")));
                    return new SoumissionValidee(id, ligne);
                },
                parametres.toArray());
    }

    /** Réponses du formulaire : la dernière valeur corrigée, sinon la valeur reçue de Kobo. */
    private Map<String, String> reponses(UUID idSoumission, String donneesBrutes) {
        Map<String, String> corrigees = valeursCorrigees(idSoumission);
        Map<String, String> reponses = new LinkedHashMap<>();
        JsonNode n = lireJson(donneesBrutes);
        Iterator<Map.Entry<String, JsonNode>> champs = n.fields();
        while (champs.hasNext()) {
            Map.Entry<String, JsonNode> champ = champs.next();
            if (estQuestion(champ.getKey())) {
                reponses.put(champ.getKey(), corrigees.getOrDefault(champ.getKey(), texte(champ.getValue())));
            }
        }
        return reponses;
    }

    private Map<String, String> valeursCorrigees(UUID idSoumission) {
        Map<String, String> corrigees = new HashMap<>();
        jdbc.query("""
                SELECT DISTINCT ON (champ) champ, valeur_apres #>> '{}' AS valeur
                FROM phaos.correction WHERE id_soumission = ? ORDER BY champ, date_correction DESC""",
                rs -> { corrigees.put(rs.getString("champ"), rs.getString("valeur")); }, idSoumission);
        return corrigees;
    }

    /** Les métadonnées techniques de Kobo (_id, _uuid, meta/…, formhub/…) ne sont pas des questions. */
    private static boolean estQuestion(String cle) {
        return !cle.startsWith("_") && !cle.startsWith("meta/") && !cle.startsWith("formhub/");
    }

    private JsonNode lireJson(String donneesBrutes) {
        try {
            return json.readTree(donneesBrutes);
        } catch (JsonProcessingException e) {
            log.warn("Donnée brute illisible, seules les colonnes fixes seront remplies : {}", e.getMessage());
            return json.createObjectNode();
        }
    }

    // ------------------------------------------------------------------ écriture (effets de bord)

    private UUID enregistrerExport(Perimetre p, FormatExport format, List<SoumissionValidee> validees,
                                   String nomFichier, UUID idAuteur) {
        UUID idExport = jdbc.queryForObject("""
                INSERT INTO phaos.export_donnees (format, filtres, nb_enregistrements, chemin_fichier, statut, id_demandeur)
                VALUES (?, jsonb_build_object('mission', ?::text, 'site', ?::text, 'statut', 'valide'), ?, ?, 'succes', ?)
                RETURNING id_export""", UUID.class, format.extension, p.mission(), p.site(), validees.size(), nomFichier, idAuteur);
        validees.forEach(v -> jdbc.update("INSERT INTO phaos.exporter (id_export, id_soumission) VALUES (?, ?)",
                idExport, v.id()));
        return idExport;
    }

    // ------------------------------------------------------------------ outils

    private static String nomFichier(Perimetre p, FormatExport format) {
        return "PHAOS_FIELD_export_" + (p.mission() == null ? "tout" : p.mission())
                + "_" + OffsetDateTime.now(MADAGASCAR).format(DATE_FICHIER) + "." + format.extension;
    }

    private static String dateMadagascar(OffsetDateTime d) {
        return d == null ? "" : d.atZoneSameInstant(MADAGASCAR).format(DATE_CELLULE);
    }

    private static String texte(JsonNode valeur) {
        return valeur.isValueNode() ? valeur.asText() : valeur.toString();
    }
}
