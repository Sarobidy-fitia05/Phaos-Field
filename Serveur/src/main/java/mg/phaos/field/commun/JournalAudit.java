package mg.phaos.field.commun;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Seul point d'écriture du journal d'audit (table phaos.journal_audit).
 * Effet de bord maîtrisé : une écriture du journal qui échoue est signalée dans les journaux du serveur,
 * mais n'annule jamais l'action métier qu'elle décrit.
 */
@Component
public class JournalAudit {

    private static final Logger log = LoggerFactory.getLogger(JournalAudit.class);

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public JournalAudit(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * Un évènement à tracer. Immuable.
     * @param idAuteur null pour une action du système (import planifié, contrôle automatique)
     */
    public record Evenement(String action, String typeEntite, UUID idEntite, boolean reussi,
                            Map<String, ?> details, UUID idAuteur) {

        /** Copie défensive des détails ; les valeurs nulles sont écartées (Map.copyOf les refuse). */
        public Evenement {
            Map<String, Object> sansNull = new LinkedHashMap<>();
            if (details != null) {
                details.forEach((cle, valeur) -> {
                    if (valeur != null) {
                        sansNull.put(cle, valeur);
                    }
                });
            }
            details = Collections.unmodifiableMap(sansNull);
        }

        public static Evenement reussite(String action, String typeEntite, UUID idEntite,
                                         Map<String, ?> details, UUID idAuteur) {
            return new Evenement(action, typeEntite, idEntite, true, details, idAuteur);
        }

        public static Evenement echec(String action, String typeEntite, UUID idEntite,
                                      Map<String, ?> details, UUID idAuteur) {
            return new Evenement(action, typeEntite, idEntite, false, details, idAuteur);
        }
    }

    public void enregistrer(Evenement e) {
        try {
            jdbc.update("""
                    INSERT INTO phaos.journal_audit (action, type_entite, id_entite, resultat, details, id_utilisateur)
                    VALUES (?, ?, ?, ?, ?::jsonb, ?)""",
                    e.action(), e.typeEntite(), e.idEntite(), e.reussi() ? "succes" : "echec",
                    enJson(e.details()), e.idAuteur());
        } catch (RuntimeException | JsonProcessingException ex) {
            log.warn("Journal d'audit non écrit ({}) : {}", e.action(), ex.getMessage());
        }
    }

    private String enJson(Map<String, ?> details) throws JsonProcessingException {
        return json.writeValueAsString(details);
    }
}
