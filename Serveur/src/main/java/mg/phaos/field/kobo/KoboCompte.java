package mg.phaos.field.kobo;

import com.fasterxml.jackson.databind.JsonNode;

/** Résultat de /me/ : nom du compte et validité du jeton. */
public record KoboCompte(String nomUtilisateur, boolean jetonValide) {

    static KoboCompte depuis(JsonNode me) {
        String nom = (me != null && me.hasNonNull("username")) ? me.get("username").asText() : "";
        boolean valide = !nom.isBlank() && !"AnonymousUser".equalsIgnoreCase(nom);
        return new KoboCompte(nom, valide);
    }
}
