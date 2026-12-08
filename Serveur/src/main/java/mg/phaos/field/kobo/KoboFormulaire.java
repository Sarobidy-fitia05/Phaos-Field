package mg.phaos.field.kobo;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Résumé d'un formulaire Kobo (asset de type survey).
 * @param versionDeployee uid de la version déployée (deployed_version_id), null si le formulaire n'est pas déployé
 */
public record KoboFormulaire(String uid, String nom, boolean deploye, long nombreSoumissions, String versionDeployee) {

    static KoboFormulaire depuis(JsonNode a) {
        return new KoboFormulaire(
                a.path("uid").asText(),
                a.path("name").asText(),
                a.path("deployment__active").asBoolean(false),
                a.path("deployment__submission_count").asLong(0),
                a.hasNonNull("deployed_version_id") ? a.get("deployed_version_id").asText() : null);
    }
}
