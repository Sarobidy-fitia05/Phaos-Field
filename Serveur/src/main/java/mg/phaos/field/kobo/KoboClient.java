package mg.phaos.field.kobo;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Accès en lecture à l'API KoboToolbox v2.
 * Constat des tests API (T02) : un jeton invalide ne provoque pas d'erreur sur /api/v2/assets/,
 * mais une liste vide. Le jeton est donc toujours vérifié avec /me/ avant un import.
 */
@Component
public class KoboClient {

    private final RestClient rest;

    public KoboClient(RestClient koboRestClient) {
        this.rest = koboRestClient;
    }

    /** Compte associé au jeton (appel /me/). */
    public KoboCompte compteCourant() {
        JsonNode me = rest.get().uri("/me/?format=json").retrieve().body(JsonNode.class);
        return KoboCompte.depuis(me);
    }

    /** Formulaires du compte (assets de type survey). */
    public List<KoboFormulaire> formulaires() {
        JsonNode page = rest.get()
                .uri("/api/v2/assets/?format=json&q=asset_type:survey&limit=100")
                .retrieve().body(JsonNode.class);
        List<KoboFormulaire> resultat = new ArrayList<>();
        if (page != null && page.has("results")) {
            page.get("results").forEach(a -> resultat.add(KoboFormulaire.depuis(a)));
        }
        return resultat;
    }

    /**
     * Soumissions d'un formulaire, page par page (limit / start).
     * Si "depuis" est fourni, seules les soumissions reçues par Kobo à partir de cette date sont lues.
     */
    public List<JsonNode> soumissions(String uidFormulaire, String depuis) {
        final int limite = 500;
        List<JsonNode> toutes = new ArrayList<>();
        int debut = 0;
        while (true) {
            JsonNode page;
            if (depuis == null || depuis.isBlank()) {
                page = rest.get()
                        .uri("/api/v2/assets/{uid}/data/?format=json&sort={tri}&limit={l}&start={s}",
                                uidFormulaire, "{\"_id\":1}", limite, debut)
                        .retrieve().body(JsonNode.class);
            } else {
                page = rest.get()
                        .uri("/api/v2/assets/{uid}/data/?format=json&sort={tri}&limit={l}&start={s}&query={q}",
                                uidFormulaire, "{\"_id\":1}", limite, debut,
                                "{\"_submission_time\":{\"$gte\":\"" + depuis + "\"}}")
                        .retrieve().body(JsonNode.class);
            }
            if (page == null || !page.has("results")) {
                break;
            }
            page.get("results").forEach(toutes::add);
            if (page.path("next").isNull() || page.path("next").isMissingNode() || page.get("results").isEmpty()) {
                break;
            }
            debut += limite;
        }
        return toutes;
    }
}