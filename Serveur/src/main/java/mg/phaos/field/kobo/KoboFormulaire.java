package mg.phaos.field.kobo;

import com.fasterxml.jackson.databind.JsonNode;

/** Résumé d'un formulaire Kobo (asset de type survey). */
public record KoboFormulaire(String uid, String nom, boolean deploye, long nombreSoumissions) {

    static KoboFormulaire depuis(JsonNode a) {
        return new KoboFormulaire(
                a.path("uid").asText(),
                a.path("name").asText(),
                a.path("deployment__active").asBoolean(false),
                a.path("deployment__submission_count").asLong(0));
    }
}
