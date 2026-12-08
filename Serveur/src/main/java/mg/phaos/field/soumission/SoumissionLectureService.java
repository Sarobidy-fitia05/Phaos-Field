package mg.phaos.field.soumission;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Lecture des soumissions pour l'écran de supervision (process P2).
 * Aucune écriture ici : les actions du superviseur sont dans un service séparé.
 */
@Service
public class SoumissionLectureService {

    public static final Set<String> STATUTS = Set.of("collecte", "a_verifier", "corrige", "valide", "rejete");

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public SoumissionLectureService(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Filtres de la liste ; un filtre null n'est pas appliqué. */
    public record Filtres(String mission, String site, String statut, String enqueteur, LocalDate du, LocalDate au) {}

    public record Page(long total, int page, int taille, List<Map<String, Object>> elements) {}

    private static final String FROM = """
            FROM phaos.soumission s
            JOIN phaos.mission m             ON m.id_mission = s.id_mission
            JOIN phaos.site si               ON si.id_site = s.id_site
            LEFT JOIN phaos.unite_observee u ON u.id_unite = s.id_unite
            JOIN phaos.version_formulaire v  ON v.id_version = s.id_version
            JOIN phaos.formulaire f          ON f.id_formulaire = v.id_formulaire
            JOIN phaos.utilisateur e         ON e.id_utilisateur = s.id_enqueteur
            """;

    public Page liste(Filtres f, int page, int taille) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        List<Object> p = new ArrayList<>();
        if (f.mission() != null)   { where.append(" AND m.code_mission = ?");          p.add(f.mission()); }
        if (f.site() != null)      { where.append(" AND si.code_site = ?");            p.add(f.site()); }
        if (f.statut() != null)    { where.append(" AND s.statut = ?");                p.add(f.statut()); }
        if (f.enqueteur() != null) { where.append(" AND e.nom_utilisateur_kobo = ?");  p.add(f.enqueteur()); }
        // Période sur la fin de saisie (ou la réception par Kobo si la fin de saisie est absente), jours de Madagascar
        String jour = "(coalesce(s.date_fin_saisie, s.date_soumission_kobo) AT TIME ZONE 'Indian/Antananarivo')::date";
        if (f.du() != null)        { where.append(" AND ").append(jour).append(" >= ?"); p.add(f.du()); }
        if (f.au() != null)        { where.append(" AND ").append(jour).append(" <= ?"); p.add(f.au()); }

        Long total = jdbc.queryForObject("SELECT count(*) " + FROM + where, Long.class, p.toArray());

        List<Object> pp = new ArrayList<>(p);
        pp.add(taille);
        pp.add((long) page * taille);
        List<Map<String, Object>> elements = jdbc.queryForList("""
                SELECT s.id_soumission AS id, s.reference, s.statut,
                       m.code_mission AS mission, si.code_site AS site, si.nom AS site_nom, si.localite,
                       u.code_unite AS unite, f.code_formulaire AS formulaire, v.numero_version AS version,
                       coalesce(e.nom_utilisateur_kobo, e.nom) AS enqueteur,
                       s.date_fin_saisie, s.date_soumission_kobo, s.date_reception,
                       (SELECT count(*) FROM phaos.anomalie a JOIN phaos.controle c ON c.id_controle = a.id_controle
                         WHERE c.id_soumission = s.id_soumission AND a.statut = 'ouverte') AS anomalies_ouvertes
                """ + FROM + where + " ORDER BY s.date_soumission_kobo DESC, s.reference DESC LIMIT ? OFFSET ?",
                pp.toArray());
        return new Page(total == null ? 0 : total, page, taille, elements);
    }

    /** Détail complet d'une soumission, ou null si elle n'existe pas. */
    public Map<String, Object> detail(UUID id) {
        List<Map<String, Object>> l = jdbc.queryForList("""
                SELECT s.id_soumission AS id, s.reference, s.statut, s.instance_id, s.id_kobo,
                       m.code_mission AS mission, m.nom AS mission_nom, si.code_site AS site, si.nom AS site_nom,
                       si.localite, si.latitude AS site_latitude, si.longitude AS site_longitude,
                       u.code_unite AS unite, f.code_formulaire AS formulaire, f.titre AS formulaire_titre,
                       v.numero_version AS version, coalesce(e.nom_utilisateur_kobo, e.nom) AS enqueteur,
                       s.date_debut_saisie, s.date_fin_saisie, s.date_soumission_kobo, s.date_reception,
                       s.latitude, s.longitude, s.precision_gps, s.identifiant_appareil,
                       CASE WHEN s.geom IS NOT NULL AND si.geom IS NOT NULL
                            THEN round(ST_Distance(s.geom::geography, si.geom::geography)) END AS distance_site_m,
                       s.donnees_brutes::text AS donnees_brutes
                """ + FROM + " WHERE s.id_soumission = ?", id);
        if (l.isEmpty()) {
            return null;
        }
        Map<String, Object> s = new LinkedHashMap<>(l.get(0));
        String brut = (String) s.remove("donnees_brutes");

        // Dernière valeur corrigée par champ (la valeur brute, elle, ne change jamais : RG-01)
        Map<String, String> corrigees = new LinkedHashMap<>();
        jdbc.query("""
                SELECT DISTINCT ON (champ) champ, valeur_apres #>> '{}' AS valeur
                FROM phaos.correction WHERE id_soumission = ? ORDER BY champ, date_correction DESC""",
                rs -> { corrigees.put(rs.getString("champ"), rs.getString("valeur")); }, id);

        Map<String, Object> d = new LinkedHashMap<>();
        d.put("soumission", s);
        d.put("donnees", donnees(brut, corrigees));
        d.put("anomalies", jdbc.queryForList("""
                SELECT a.id_anomalie AS id, r.code_regle, r.libelle AS regle, a.champ, a.description, a.gravite,
                       a.statut, a.date_detection, a.date_resolution
                FROM phaos.anomalie a JOIN phaos.controle c ON c.id_controle = a.id_controle
                JOIN phaos.regle_controle r ON r.id_regle = a.id_regle
                WHERE c.id_soumission = ?
                ORDER BY CASE a.gravite WHEN 'bloquante' THEN 1 WHEN 'majeure' THEN 2 WHEN 'mineure' THEN 3 ELSE 4 END,
                         r.code_regle""", id));
        d.put("corrections", jdbc.queryForList("""
                SELECT c.id_correction AS id, c.champ, c.valeur_avant #>> '{}' AS valeur_avant,
                       c.valeur_apres #>> '{}' AS valeur_apres, c.motif, c.source, c.date_correction,
                       coalesce(u.prenom || ' ' || u.nom, u.nom) AS auteur
                FROM phaos.correction c JOIN phaos.utilisateur u ON u.id_utilisateur = c.id_auteur
                WHERE c.id_soumission = ? ORDER BY c.date_correction DESC""", id));
        d.put("historique", jdbc.queryForList("""
                SELECT h.ancien_statut, h.nouveau_statut, h.commentaire, h.date_changement,
                       coalesce(u.prenom || ' ' || u.nom, u.nom, 'système') AS par
                FROM phaos.historique_statut h LEFT JOIN phaos.utilisateur u ON u.id_utilisateur = h.id_utilisateur
                WHERE h.id_soumission = ? ORDER BY h.date_changement DESC""", id));
        d.put("medias", jdbc.queryForList("""
                SELECT id_media AS id, champ, nom_fichier, type_mime, chemin_stockage AS lien_drive
                FROM phaos.media WHERE id_soumission = ? ORDER BY champ, nom_fichier""", id));
        return d;
    }

    /**
     * Les réponses du formulaire, une ligne par question : valeur brute (Kobo) et valeur corrigée (si correction).
     * Les métadonnées techniques de Kobo (_id, _uuid, meta/…, formhub/…) sont laissées de côté.
     * Une répétition (liste de réponses) est rendue en texte JSON.
     */
    private List<Map<String, Object>> donnees(String brut, Map<String, String> corrigees) {
        List<Map<String, Object>> lignes = new ArrayList<>();
        JsonNode n;
        try {
            n = json.readTree(brut);
        } catch (Exception e) {
            return lignes;
        }
        Iterator<Map.Entry<String, JsonNode>> it = n.fields();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> e = it.next();
            String k = e.getKey();
            if (k.startsWith("_") || k.startsWith("meta/") || k.startsWith("formhub/")) {
                continue;
            }
            Map<String, Object> ligne = new LinkedHashMap<>();
            ligne.put("champ", k);
            ligne.put("question", k.substring(k.lastIndexOf('/') + 1));
            ligne.put("valeur_brute", e.getValue().isValueNode() ? e.getValue().asText() : e.getValue().toString());
            ligne.put("valeur_corrigee", corrigees.get(k));
            lignes.add(ligne);
        }
        return lignes;
    }

    /** Valeurs des filtres de l'écran (missions, sites, enquêteurs, statuts). */
    public Map<String, Object> referentiel() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("missions", jdbc.queryForList(
                "SELECT code_mission AS code, nom, statut FROM phaos.mission ORDER BY code_mission"));
        r.put("sites", jdbc.queryForList(
                "SELECT code_site AS code, nom, localite FROM phaos.site ORDER BY code_site"));
        r.put("enqueteurs", jdbc.queryForList("""
                SELECT DISTINCT e.nom_utilisateur_kobo AS code, e.nom, e.prenom
                FROM phaos.utilisateur e JOIN phaos.soumission s ON s.id_enqueteur = e.id_utilisateur
                ORDER BY 1"""));
        r.put("formulaires", jdbc.queryForList(
                "SELECT code_formulaire AS code, titre, uid_asset_kobo AS uid FROM phaos.formulaire ORDER BY code_formulaire"));
        r.put("statuts", List.of("collecte", "a_verifier", "corrige", "valide", "rejete"));
        return r;
    }
}
