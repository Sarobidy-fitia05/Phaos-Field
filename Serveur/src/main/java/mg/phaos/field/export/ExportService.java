package mg.phaos.field.export;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Process P3 (MVP) : export CSV des soumissions VALIDÉES uniquement, avec la valeur corrigée quand elle existe.
 * Chaque export est enregistré (export_donnees + exporter) : on sait qui a exporté quoi et quand.
 * Format : séparateur « ; », UTF-8 avec BOM, pour une ouverture directe dans Excel en français.
 */
@Service
public class ExportService {

    private static final ZoneId MADAGASCAR = ZoneId.of("Indian/Antananarivo");
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final ObjectMapper json;

    public ExportService(JdbcTemplate jdbc, TransactionTemplate tx, ObjectMapper json) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.json = json;
    }

    public static class ExportRefuse extends RuntimeException {
        public ExportRefuse(String message) {
            super(message);
        }
    }

    public record FichierCsv(String nom, String contenu, int lignes) {}

    public FichierCsv exporterCsv(String mission, String site, String auteur) {
        if (auteur == null || auteur.isBlank()) {
            throw new ExportRefuse("Le paramètre « auteur » est obligatoire (email ou compte Kobo)");
        }
        return tx.execute(t -> {
            UUID idAuteur;
            try {
                idAuteur = jdbc.queryForObject("""
                        SELECT id_utilisateur FROM phaos.utilisateur
                        WHERE (lower(email) = lower(?) OR nom_utilisateur_kobo = ?) AND statut = 'actif'""",
                        UUID.class, auteur.trim(), auteur.trim());
            } catch (EmptyResultDataAccessException e) {
                throw new ExportRefuse("Auteur inconnu ou inactif : " + auteur);
            }

            StringBuilder where = new StringBuilder(" WHERE s.statut = 'valide'");
            List<Object> p = new ArrayList<>();
            if (mission != null && !mission.isBlank()) { where.append(" AND m.code_mission = ?"); p.add(mission.trim()); }
            if (site != null && !site.isBlank())       { where.append(" AND si.code_site = ?");   p.add(site.trim()); }

            List<Map<String, Object>> lignes = jdbc.queryForList("""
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
                    """ + where + " ORDER BY s.reference", p.toArray());

            // Réponses : valeur corrigée (dernière correction) sinon valeur brute ; colonnes = union des questions
            Set<String> questions = new LinkedHashSet<>();
            List<Map<String, String>> reponses = new ArrayList<>();
            for (Map<String, Object> l : lignes) {
                UUID id = (UUID) l.get("id_soumission");
                Map<String, String> corr = new HashMap<>();
                jdbc.query("""
                        SELECT DISTINCT ON (champ) champ, valeur_apres #>> '{}' AS v
                        FROM phaos.correction WHERE id_soumission = ? ORDER BY champ, date_correction DESC""",
                        rs -> { corr.put(rs.getString("champ"), rs.getString("v")); }, id);
                Map<String, String> r = new LinkedHashMap<>();
                try {
                    JsonNode n = json.readTree((String) l.get("donnees"));
                    Iterator<Map.Entry<String, JsonNode>> it = n.fields();
                    while (it.hasNext()) {
                        Map.Entry<String, JsonNode> e = it.next();
                        String k = e.getKey();
                        if (k.startsWith("_") || k.startsWith("meta/") || k.startsWith("formhub/")) {
                            continue;
                        }
                        questions.add(k);
                        r.put(k, corr.containsKey(k) ? corr.get(k)
                                : e.getValue().isValueNode() ? e.getValue().asText() : e.getValue().toString());
                    }
                } catch (Exception ignore) {
                    // donnée brute illisible : seules les colonnes fixes seront remplies
                }
                reponses.add(r);
            }

            StringBuilder csv = new StringBuilder("﻿");
            List<String> entete = new ArrayList<>(List.of("reference", "mission", "site", "unite", "enqueteur",
                    "version", "fin_saisie", "latitude", "longitude", "precision_gps"));
            entete.addAll(questions);
            ligne(csv, entete);
            for (int i = 0; i < lignes.size(); i++) {
                Map<String, Object> l = lignes.get(i);
                List<String> c = new ArrayList<>();
                c.add(txt(l.get("reference")));
                c.add(txt(l.get("code_mission")));
                c.add(txt(l.get("code_site")));
                c.add(txt(l.get("code_unite")));
                c.add(txt(l.get("enqueteur")));
                c.add(txt(l.get("numero_version")));
                c.add(date(l.get("date_fin_saisie")));
                c.add(txt(l.get("latitude")));
                c.add(txt(l.get("longitude")));
                c.add(txt(l.get("precision_gps")));
                for (String q : questions) {
                    c.add(reponses.get(i).getOrDefault(q, ""));
                }
                ligne(csv, c);
            }

            Map<String, Object> filtres = new LinkedHashMap<>();
            filtres.put("mission", mission);
            filtres.put("site", site);
            filtres.put("statut", "valide");
            String nom = "PHAOS_FIELD_export_" + (mission == null || mission.isBlank() ? "tout" : mission.trim())
                    + "_" + OffsetDateTime.now(MADAGASCAR).format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmm")) + ".csv";
            UUID idExport;
            try {
                idExport = jdbc.queryForObject("""
                        INSERT INTO phaos.export_donnees (format, filtres, nb_enregistrements, chemin_fichier, statut, id_demandeur)
                        VALUES ('csv', ?::jsonb, ?, ?, 'succes', ?) RETURNING id_export""", UUID.class,
                        json.writeValueAsString(filtres), lignes.size(), nom, idAuteur);
            } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                throw new IllegalStateException(e);
            }
            for (Map<String, Object> l : lignes) {
                jdbc.update("INSERT INTO phaos.exporter (id_export, id_soumission) VALUES (?, ?)",
                        idExport, l.get("id_soumission"));
            }
            jdbc.update("""
                    INSERT INTO phaos.journal_audit (action, type_entite, id_entite, resultat, details, id_utilisateur)
                    VALUES ('EXPORT', 'export_donnees', ?, 'succes', ?::jsonb, ?)""",
                    idExport, "{\"lignes\": " + lignes.size() + ", \"format\": \"csv\"}", idAuteur);
            return new FichierCsv(nom, csv.toString(), lignes.size());
        });
    }

    public List<Map<String, Object>> exports() {
        return jdbc.queryForList("""
                SELECT x.id_export AS id, x.date_export, x.format, x.filtres::text AS filtres, x.nb_enregistrements,
                       x.chemin_fichier AS fichier, coalesce(u.prenom || ' ' || u.nom, u.nom) AS demandeur
                FROM phaos.export_donnees x JOIN phaos.utilisateur u ON u.id_utilisateur = x.id_demandeur
                ORDER BY x.date_export DESC LIMIT 50""");
    }

    private static void ligne(StringBuilder sb, List<String> cellules) {
        for (int i = 0; i < cellules.size(); i++) {
            if (i > 0) {
                sb.append(';');
            }
            String v = cellules.get(i) == null ? "" : cellules.get(i);
            if (v.contains(";") || v.contains("\"") || v.contains("\n") || v.contains("\r")) {
                v = "\"" + v.replace("\"", "\"\"") + "\"";
            }
            sb.append(v);
        }
        sb.append("\r\n");
    }

    /** Date en heure de Madagascar ; le pilote JDBC renvoie un Timestamp pour une colonne TIMESTAMPTZ. */
    private static String date(Object o) {
        if (o instanceof java.sql.Timestamp ts) {
            return ts.toInstant().atZone(MADAGASCAR).format(FMT);
        }
        if (o instanceof OffsetDateTime d) {
            return d.atZoneSameInstant(MADAGASCAR).format(FMT);
        }
        return txt(o);
    }

    private static String txt(Object o) {
        return o == null ? "" : o.toString();
    }
}
