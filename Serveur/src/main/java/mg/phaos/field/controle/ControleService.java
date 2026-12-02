package mg.phaos.field.controle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Process P1, étapes 6 et 7 : contrôle automatique des soumissions au statut « collecte ».
 * Pour chaque soumission : applique les règles actives de phaos.regle_controle, enregistre un CONTROLE
 * et ses ANOMALIES, puis passe la soumission à « a_verifier » (même sans anomalie : le superviseur revoit tout).
 * Une soumission déjà contrôlée n'est jamais recontrôlée (pas d'anomalies en double).
 */
@Service
public class ControleService {

    private static final Logger log = LoggerFactory.getLogger(ControleService.class);

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final ObjectMapper json;

    public ControleService(JdbcTemplate jdbc, TransactionTemplate tx, ObjectMapper json) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.json = json;
    }

    public record AnomalieDetectee(UUID idRegle, String codeRegle, String champ, String description, String gravite) {}

    public record ResultatControle(UUID idSoumission, String reference, int nbAnomalies, List<AnomalieDetectee> anomalies) {}

    /** Contrôle toutes les soumissions encore au statut « collecte ». Appelé après chaque import. */
    public List<ResultatControle> controlerEnAttente() {
        List<UUID> ids = jdbc.queryForList(
                "SELECT id_soumission FROM phaos.soumission WHERE statut = 'collecte' ORDER BY date_soumission_kobo",
                UUID.class);
        List<ResultatControle> resultats = new ArrayList<>();
        for (UUID id : ids) {
            try {
                ResultatControle r = tx.execute(statut -> controler(id));
                if (r != null) {
                    resultats.add(r);
                }
            } catch (Exception e) {
                // La soumission reste « collecte » : elle sera recontrôlée au prochain passage.
                log.warn("Contrôle de la soumission {} impossible : {}", id, e.getMessage());
            }
        }
        if (!resultats.isEmpty()) {
            log.info("Contrôle automatique : {} soumission(s), {} anomalie(s)", resultats.size(),
                    resultats.stream().mapToInt(ResultatControle::nbAnomalies).sum());
        }
        return resultats;
    }

    /** Contrôle une soumission (dans la transaction de l'appelant). Renvoie null si elle n'est pas au statut « collecte ». */
    private ResultatControle controler(UUID id) {
        Map<String, Object> s = jdbc.queryForMap("""
                SELECT reference, statut, donnees_brutes::text AS donnees, date_debut_saisie, date_fin_saisie
                FROM phaos.soumission WHERE id_soumission = ? FOR UPDATE""", id);
        if (!"collecte".equals(s.get("statut"))) {
            return null;
        }
        JsonNode donnees;
        try {
            donnees = json.readTree((String) s.get("donnees"));
        } catch (Exception e) {
            throw new IllegalStateException("donnees_brutes illisible pour " + s.get("reference"), e);
        }
        OffsetDateTime debut = date(id, "date_debut_saisie");
        OffsetDateTime fin = date(id, "date_fin_saisie");

        List<AnomalieDetectee> anomalies = new ArrayList<>();
        for (RegleControle r : reglesActives()) {
            Optional<String> a = switch (r.type()) {
                case "champ_manquant" -> EvaluateurRegles.champManquant(donnees, r);
                case "hors_plage" -> EvaluateurRegles.horsPlage(donnees, r);
                case "incoherence" -> EvaluateurRegles.dureeTropCourte(debut, fin, r);
                case "gps_hors_zone" -> gpsHorsZone(id, r);
                case "doublon_metier" -> doublonMetier(id, r);
                default -> Optional.empty();
            };
            a.ifPresent(desc -> anomalies.add(new AnomalieDetectee(r.id(), r.code(), r.champ(), desc, r.gravite())));
        }

        UUID idControle = jdbc.queryForObject("""
                INSERT INTO phaos.controle (resultat, nb_anomalies, id_soumission)
                VALUES (?, ?, ?) RETURNING id_controle""", UUID.class,
                anomalies.isEmpty() ? "conforme" : "anomalies", anomalies.size(), id);
        for (AnomalieDetectee a : anomalies) {
            jdbc.update("""
                    INSERT INTO phaos.anomalie (champ, description, gravite, id_controle, id_regle)
                    VALUES (?, ?, ?, ?, ?)""", a.champ(), a.description(), a.gravite(), idControle, a.idRegle());
        }
        jdbc.update("UPDATE phaos.soumission SET statut = 'a_verifier' WHERE id_soumission = ?", id);
        jdbc.update("""
                INSERT INTO phaos.historique_statut (ancien_statut, nouveau_statut, commentaire, id_soumission)
                VALUES ('collecte', 'a_verifier', ?, ?)""",
                "Contrôle automatique : " + anomalies.size() + " anomalie(s)", id);
        return new ResultatControle(id, (String) s.get("reference"), anomalies.size(), anomalies);
    }

    /** gps_hors_zone : distance entre le point de la soumission et le centre du site, comparée à "rayon_m". */
    private Optional<String> gpsHorsZone(UUID id, RegleControle r) {
        Map<String, Object> d = jdbc.queryForMap("""
                SELECT s.geom IS NULL AS sans_point, si.geom IS NULL AS site_sans_point, si.code_site,
                       CASE WHEN s.geom IS NOT NULL AND si.geom IS NOT NULL
                            THEN round(ST_Distance(s.geom::geography, si.geom::geography)) END AS distance_m
                FROM phaos.soumission s JOIN phaos.site si ON si.id_site = s.id_site
                WHERE s.id_soumission = ?""", id);
        if (Boolean.TRUE.equals(d.get("site_sans_point"))) {
            return Optional.empty();   // coordonnées du site non renseignées : contrôle impossible
        }
        if (Boolean.TRUE.equals(d.get("sans_point"))) {
            return Optional.of("Position GPS absente : impossible de vérifier la zone du site " + d.get("code_site"));
        }
        double distance = ((Number) d.get("distance_m")).doubleValue();
        double rayon = r.parametres().path("rayon_m").asDouble(500);
        if (distance > rayon) {
            return Optional.of(r.libelle() + " : " + Math.round(distance) + " m du centre du site "
                    + d.get("code_site") + " (rayon autorisé " + Math.round(rayon) + " m)");
        }
        return Optional.empty();
    }

    /** doublon_metier : une autre soumission du même enquêteur, sur le même site (et la même unité), le même jour. */
    private Optional<String> doublonMetier(UUID id, RegleControle r) {
        List<String> autres = jdbc.queryForList("""
                SELECT o.reference FROM phaos.soumission s
                JOIN phaos.soumission o ON o.id_site = s.id_site AND o.id_enqueteur = s.id_enqueteur
                     AND o.id_unite IS NOT DISTINCT FROM s.id_unite
                     AND o.id_soumission <> s.id_soumission AND o.statut <> 'rejete'
                     AND (o.date_fin_saisie AT TIME ZONE 'Indian/Antananarivo')::date
                       = (s.date_fin_saisie AT TIME ZONE 'Indian/Antananarivo')::date
                WHERE s.id_soumission = ? AND s.date_fin_saisie IS NOT NULL
                ORDER BY o.reference""", String.class, id);
        if (autres.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(r.libelle() + " : voir " + String.join(", ", autres));
    }

    private List<RegleControle> reglesActives() {
        return jdbc.query("""
                SELECT id_regle, code_regle, libelle, type_controle, champ, parametres::text AS parametres, gravite
                FROM phaos.regle_controle WHERE active ORDER BY code_regle""",
                (rs, i) -> {
                    JsonNode p;
                    try {
                        String t = rs.getString("parametres");
                        p = t == null ? json.createObjectNode() : json.readTree(t);
                    } catch (Exception e) {
                        p = json.createObjectNode();
                    }
                    return new RegleControle(rs.getObject("id_regle", UUID.class), rs.getString("code_regle"),
                            rs.getString("libelle"), rs.getString("type_controle"), rs.getString("champ"),
                            p, rs.getString("gravite"));
                });
    }

    private OffsetDateTime date(UUID id, String colonne) {
        return jdbc.queryForObject("SELECT " + colonne + " FROM phaos.soumission WHERE id_soumission = ?",
                OffsetDateTime.class, id);
    }

    /** Règles actives, pour l'écran de paramétrage et la documentation. */
    public List<Map<String, Object>> regles() {
        return jdbc.queryForList("""
                SELECT code_regle, libelle, type_controle, champ, parametres::text AS parametres, gravite, active
                FROM phaos.regle_controle ORDER BY code_regle""");
    }

    /** Anomalies d'une soumission (pour l'écran de détail du process P2). */
    public List<Map<String, Object>> anomaliesDe(UUID idSoumission) {
        return jdbc.queryForList("""
                SELECT a.id_anomalie, r.code_regle, a.champ, a.description, a.gravite, a.statut, a.date_detection
                FROM phaos.anomalie a JOIN phaos.controle c ON c.id_controle = a.id_controle
                JOIN phaos.regle_controle r ON r.id_regle = a.id_regle
                WHERE c.id_soumission = ? ORDER BY a.date_detection, r.code_regle""", idSoumission);
    }

    /** Petit bilan pour le tableau de bord : soumissions par statut et anomalies ouvertes par règle. */
    public Map<String, Object> bilan() {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("soumissions_par_statut", jdbc.queryForList(
                "SELECT statut, count(*) AS nombre FROM phaos.soumission GROUP BY statut ORDER BY statut"));
        b.put("anomalies_ouvertes_par_regle", jdbc.queryForList("""
                SELECT r.code_regle, r.libelle, r.gravite, count(*) AS ouvertes
                FROM phaos.anomalie a JOIN phaos.regle_controle r ON r.id_regle = a.id_regle
                WHERE a.statut = 'ouverte' GROUP BY r.code_regle, r.libelle, r.gravite ORDER BY r.code_regle"""));
        return b;
    }
}
