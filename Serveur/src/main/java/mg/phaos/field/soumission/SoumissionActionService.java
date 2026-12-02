package mg.phaos.field.soumission;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import mg.phaos.field.kobo.KoboClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Process P2 : actions du superviseur sur une soumission.
 * <ul>
 *   <li>Corriger un champ : la valeur brute ne change jamais (RG-01) ; la correction garde avant / après, motif, auteur.</li>
 *   <li>Résoudre ou ignorer une anomalie, avec un motif.</li>
 *   <li>Valider : refusé tant qu'une anomalie est ouverte (RG-05) ; la soumission est ensuite verrouillée.</li>
 *   <li>Rejeter : motif obligatoire.</li>
 * </ul>
 * Après une validation ou un rejet, le statut est renvoyé à Kobo puis relu. Un échec côté Kobo n'annule pas
 * la décision prise dans PHAOS FIELD : il est signalé dans la réponse et dans le journal d'audit.
 * En attendant la connexion des utilisateurs, l'auteur est donné dans le corps de la requête (email ou compte Kobo).
 */
@Service
public class SoumissionActionService {

    private static final Logger log = LoggerFactory.getLogger(SoumissionActionService.class);
    private static final Set<String> MODIFIABLES = Set.of("a_verifier", "corrige");

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final KoboClient kobo;
    private final ObjectMapper json;

    public SoumissionActionService(JdbcTemplate jdbc, TransactionTemplate tx, KoboClient kobo, ObjectMapper json) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.kobo = kobo;
        this.json = json;
    }

    /** Action refusée : le code HTTP et le message sont renvoyés tels quels au client. */
    public static class ActionRefusee extends RuntimeException {
        private final HttpStatus statut;

        public ActionRefusee(HttpStatus statut, String message) {
            super(message);
            this.statut = statut;
        }

        public HttpStatus statut() {
            return statut;
        }
    }

    // ------------------------------------------------------------------ corriger

    public Map<String, Object> corriger(UUID idSoumission, String champ, String valeur, String motif,
                                        String auteur, UUID idAnomalie) {
        exiger(champ, "champ");
        exiger(motif, "motif");
        if (valeur == null) {
            throw new ActionRefusee(HttpStatus.BAD_REQUEST, "Le champ « valeur » est obligatoire (chaîne vide acceptée)");
        }
        return tx.execute(t -> {
            UUID idAuteur = auteur(auteur);
            Map<String, Object> s = soumission(idSoumission);
            String statut = (String) s.get("statut");
            exigerModifiable(s);

            Boolean existe = jdbc.queryForObject(
                    "SELECT jsonb_exists(donnees_brutes, ?) FROM phaos.soumission WHERE id_soumission = ?", Boolean.class, champ, idSoumission);
            if (!Boolean.TRUE.equals(existe)) {
                throw new ActionRefusee(HttpStatus.BAD_REQUEST, "Champ inconnu dans cette soumission : " + champ
                        + " (utiliser le nom complet, ex. grp_localisation/superficie, donné par GET /api/soumissions/{id})");
            }
            // Valeur avant = dernière valeur corrigée, sinon valeur brute
            String avant = jdbc.queryForObject("""
                    SELECT coalesce(
                      (SELECT valeur_apres #>> '{}' FROM phaos.correction
                        WHERE id_soumission = ? AND champ = ? ORDER BY date_correction DESC LIMIT 1),
                      (SELECT donnees_brutes ->> ? FROM phaos.soumission WHERE id_soumission = ?))""",
                    String.class, idSoumission, champ, champ, idSoumission);

            if (idAnomalie != null) {
                anomalieOuverteDe(idAnomalie, idSoumission);
            }
            UUID idCorrection = jdbc.queryForObject("""
                    INSERT INTO phaos.correction (champ, valeur_avant, valeur_apres, motif, source,
                                                  id_soumission, id_auteur, id_anomalie)
                    VALUES (?, to_jsonb(?::text), to_jsonb(?::text), ?, 'superviseur', ?, ?, ?)
                    RETURNING id_correction""", UUID.class,
                    champ, avant, valeur, motif.trim(), idSoumission, idAuteur, idAnomalie);
            if (idAnomalie != null) {
                jdbc.update("UPDATE phaos.anomalie SET statut = 'resolue', date_resolution = now() WHERE id_anomalie = ?",
                        idAnomalie);
            }
            if (!"corrige".equals(statut)) {
                changerStatut(idSoumission, statut, "corrige", "Correction de " + champ + " : " + motif.trim(), idAuteur);
            }
            journal("CORRECTION", idSoumission, idAuteur, "succes",
                    Map.of("champ", champ, "avant", avant == null ? "" : avant, "apres", valeur, "motif", motif.trim()));

            Map<String, Object> r = new LinkedHashMap<>();
            r.put("idCorrection", idCorrection);
            r.put("reference", s.get("reference"));
            r.put("champ", champ);
            r.put("valeurAvant", avant);
            r.put("valeurApres", valeur);
            r.put("anomalieResolue", idAnomalie);
            r.put("statut", "corrige");
            return r;
        });
    }

    // ------------------------------------------------------------------ anomalies

    public Map<String, Object> traiterAnomalie(UUID idAnomalie, boolean resoudre, String motif, String auteur) {
        exiger(motif, "motif");
        return tx.execute(t -> {
            UUID idAuteur = auteur(auteur);
            List<UUID> ids = jdbc.queryForList("""
                    SELECT c.id_soumission FROM phaos.anomalie a JOIN phaos.controle c ON c.id_controle = a.id_controle
                    WHERE a.id_anomalie = ?""", UUID.class, idAnomalie);
            if (ids.isEmpty()) {
                throw new ActionRefusee(HttpStatus.NOT_FOUND, "Anomalie introuvable : " + idAnomalie);
            }
            UUID idSoumission = ids.get(0);
            Map<String, Object> s = soumission(idSoumission);
            exigerModifiable(s);
            String code = anomalieOuverteDe(idAnomalie, idSoumission);

            String nouveau = resoudre ? "resolue" : "ignoree";
            jdbc.update("UPDATE phaos.anomalie SET statut = ?, date_resolution = now() WHERE id_anomalie = ?",
                    nouveau, idAnomalie);
            String texte = code + (resoudre ? " résolue : " : " ignorée : ") + motif.trim();
            // Trace dans l'historique de la soumission (le statut de la soumission ne change pas)
            jdbc.update("""
                    INSERT INTO phaos.historique_statut (ancien_statut, nouveau_statut, commentaire, id_soumission, id_utilisateur)
                    VALUES (?, ?, ?, ?, ?)""", s.get("statut"), s.get("statut"), texte, idSoumission, idAuteur);
            journal(resoudre ? "ANOMALIE_RESOLUE" : "ANOMALIE_IGNOREE", idSoumission, idAuteur, "succes",
                    Map.of("anomalie", idAnomalie.toString(), "regle", code, "motif", motif.trim()));

            Map<String, Object> r = new LinkedHashMap<>();
            r.put("idAnomalie", idAnomalie);
            r.put("codeRegle", code);
            r.put("statut", nouveau);
            r.put("reference", s.get("reference"));
            r.put("anomaliesOuvertesRestantes", ouvertes(idSoumission));
            return r;
        });
    }

    // ------------------------------------------------------------------ valider / rejeter

    public Map<String, Object> valider(UUID idSoumission, String commentaire, String auteur) {
        Map<String, Object> r = tx.execute(t -> {
            UUID idAuteur = auteur(auteur);
            Map<String, Object> s = soumission(idSoumission);
            exigerModifiable(s);
            int n = ouvertes(idSoumission);
            if (n > 0) {
                throw new ActionRefusee(HttpStatus.CONFLICT, "RG-05 : validation impossible, " + n
                        + " anomalie(s) encore ouverte(s). Résoudre ou ignorer chaque anomalie avec un motif.");
            }
            String texte = "Validée et verrouillée" + (vide(commentaire) ? "" : " : " + commentaire.trim());
            changerStatut(idSoumission, (String) s.get("statut"), "valide", texte, idAuteur);
            journal("VALIDATION", idSoumission, idAuteur, "succes", Map.of("commentaire", texte));
            return resultatDecision(s, "valide", idAuteur);
        });
        return renvoyerAKobo(r, "validation_status_approved");
    }

    public Map<String, Object> rejeter(UUID idSoumission, String motif, String auteur) {
        exiger(motif, "motif");
        Map<String, Object> r = tx.execute(t -> {
            UUID idAuteur = auteur(auteur);
            Map<String, Object> s = soumission(idSoumission);
            exigerModifiable(s);
            changerStatut(idSoumission, (String) s.get("statut"), "rejete", "Rejetée : " + motif.trim(), idAuteur);
            journal("REJET", idSoumission, idAuteur, "succes", Map.of("motif", motif.trim()));
            return resultatDecision(s, "rejete", idAuteur);
        });
        return renvoyerAKobo(r, "validation_status_not_approved");
    }

    private Map<String, Object> resultatDecision(Map<String, Object> s, String statut, UUID idAuteur) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("idSoumission", s.get("id_soumission"));
        r.put("reference", s.get("reference"));
        r.put("statut", statut);
        r.put("uidFormulaire", s.get("uid_asset_kobo"));
        r.put("idKobo", s.get("id_kobo"));
        r.put("idAuteur", idAuteur);
        return r;
    }

    /** Envoie la décision à Kobo et la relit ; le résultat (ok / écart / échec) est ajouté à la réponse et au journal. */
    private Map<String, Object> renvoyerAKobo(Map<String, Object> r, String uidStatut) {
        String uidFormulaire = (String) r.remove("uidFormulaire");
        Object idKobo = r.remove("idKobo");
        UUID idAuteur = (UUID) r.remove("idAuteur");
        UUID idSoumission = (UUID) r.get("idSoumission");
        String etat;
        if (idKobo == null) {
            etat = "non envoyé : _id Kobo inconnu";
        } else {
            try {
                String relu = kobo.changerStatutValidation(uidFormulaire, ((Number) idKobo).longValue(), uidStatut);
                etat = uidStatut.equals(relu) ? "ok" : "écart : Kobo indique " + relu;
            } catch (Exception e) {
                etat = "échec : " + e.getClass().getSimpleName();
                log.warn("Statut Kobo non mis à jour pour {} : {}", r.get("reference"), e.getMessage());
            }
        }
        journal("STATUT_KOBO", idSoumission, idAuteur, "ok".equals(etat) ? "succes" : "echec",
                Map.of("statut_kobo", uidStatut, "resultat", etat));
        r.put("kobo", etat);
        return r;
    }

    // ------------------------------------------------------------------ outils

    private Map<String, Object> soumission(UUID id) {
        List<Map<String, Object>> l = jdbc.queryForList("""
                SELECT s.id_soumission, s.reference, s.statut, s.id_kobo, f.uid_asset_kobo
                FROM phaos.soumission s
                JOIN phaos.version_formulaire v ON v.id_version = s.id_version
                JOIN phaos.formulaire f ON f.id_formulaire = v.id_formulaire
                WHERE s.id_soumission = ? FOR UPDATE OF s""", id);
        if (l.isEmpty()) {
            throw new ActionRefusee(HttpStatus.NOT_FOUND, "Soumission introuvable : " + id);
        }
        return l.get(0);
    }

    private void exigerModifiable(Map<String, Object> s) {
        String statut = (String) s.get("statut");
        if (!MODIFIABLES.contains(statut)) {
            String raison = switch (statut) {
                case "valide" -> "elle est validée et verrouillée";
                case "rejete" -> "elle est rejetée";
                case "collecte" -> "elle n'est pas encore contrôlée (POST /api/controles/en-attente)";
                default -> "son statut est " + statut;
            };
            throw new ActionRefusee(HttpStatus.CONFLICT, "Action impossible sur " + s.get("reference") + " : " + raison);
        }
    }

    /** Vérifie que l'anomalie appartient à la soumission et qu'elle est ouverte ; renvoie le code de sa règle. */
    private String anomalieOuverteDe(UUID idAnomalie, UUID idSoumission) {
        List<Map<String, Object>> l = jdbc.queryForList("""
                SELECT a.statut, r.code_regle, c.id_soumission
                FROM phaos.anomalie a JOIN phaos.controle c ON c.id_controle = a.id_controle
                JOIN phaos.regle_controle r ON r.id_regle = a.id_regle
                WHERE a.id_anomalie = ?""", idAnomalie);
        if (l.isEmpty() || !idSoumission.equals(l.get(0).get("id_soumission"))) {
            throw new ActionRefusee(HttpStatus.NOT_FOUND, "Anomalie introuvable pour cette soumission : " + idAnomalie);
        }
        if (!"ouverte".equals(l.get(0).get("statut"))) {
            throw new ActionRefusee(HttpStatus.CONFLICT, "Anomalie déjà traitée (statut " + l.get(0).get("statut") + ")");
        }
        return (String) l.get(0).get("code_regle");
    }

    private int ouvertes(UUID idSoumission) {
        Integer n = jdbc.queryForObject("""
                SELECT count(*) FROM phaos.anomalie a JOIN phaos.controle c ON c.id_controle = a.id_controle
                WHERE c.id_soumission = ? AND a.statut = 'ouverte'""", Integer.class, idSoumission);
        return n == null ? 0 : n;
    }

    private void changerStatut(UUID id, String ancien, String nouveau, String commentaire, UUID idAuteur) {
        jdbc.update("UPDATE phaos.soumission SET statut = ? WHERE id_soumission = ?", nouveau, id);
        jdbc.update("""
                INSERT INTO phaos.historique_statut (ancien_statut, nouveau_statut, commentaire, id_soumission, id_utilisateur)
                VALUES (?, ?, ?, ?, ?)""", ancien, nouveau, commentaire, id, idAuteur);
    }

    /** Auteur de l'action : email ou compte Kobo d'un utilisateur actif. */
    private UUID auteur(String auteur) {
        exiger(auteur, "auteur");
        try {
            return jdbc.queryForObject("""
                    SELECT id_utilisateur FROM phaos.utilisateur
                    WHERE (lower(email) = lower(?) OR nom_utilisateur_kobo = ?) AND statut = 'actif'""",
                    UUID.class, auteur.trim(), auteur.trim());
        } catch (EmptyResultDataAccessException e) {
            throw new ActionRefusee(HttpStatus.BAD_REQUEST, "Auteur inconnu ou inactif : " + auteur);
        }
    }

    private void journal(String action, UUID idSoumission, UUID idAuteur, String resultat, Map<String, Object> details) {
        try {
            jdbc.update("""
                    INSERT INTO phaos.journal_audit (action, type_entite, id_entite, resultat, details, id_utilisateur)
                    VALUES (?, 'soumission', ?, ?, ?::jsonb, ?)""",
                    action, idSoumission, resultat, json.writeValueAsString(details), idAuteur);
        } catch (Exception e) {
            log.warn("Journal d'audit non écrit ({}) : {}", action, e.getMessage());
        }
    }

    private static void exiger(String v, String nom) {
        if (vide(v)) {
            throw new ActionRefusee(HttpStatus.BAD_REQUEST, "Le champ « " + nom + " » est obligatoire");
        }
    }

    private static boolean vide(String v) {
        return v == null || v.isBlank();
    }
}
