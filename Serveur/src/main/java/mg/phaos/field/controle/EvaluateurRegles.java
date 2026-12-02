package mg.phaos.field.controle;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Optional;
import mg.phaos.field.importation.SoumissionKobo;

/**
 * Règles qui se vérifient sur la seule soumission (sans requête en base) :
 * champ manquant, valeur hors plage, durée de saisie.
 * Les règles qui ont besoin de la base (GPS hors zone, doublon métier) sont dans ControleService.
 * Chaque méthode renvoie la description de l'anomalie, ou vide si la règle est respectée.
 */
public final class EvaluateurRegles {

    private EvaluateurRegles() {}

    /** champ_manquant : la question n'a pas de réponse. */
    public static Optional<String> champManquant(JsonNode donnees, RegleControle r) {
        if (SoumissionKobo.champ(donnees, r.champ()) == null) {
            return Optional.of(r.libelle() + " (question « " + r.champ() + " » sans réponse)");
        }
        return Optional.empty();
    }

    /**
     * hors_plage : la valeur numérique sort de [min, max].
     * Paramètre "index" : pour un point GPS « lat lon altitude précision », numéro de la valeur à lire (3 = précision).
     * Une question sans réponse n'est pas signalée ici (c'est le rôle de champ_manquant).
     */
    public static Optional<String> horsPlage(JsonNode donnees, RegleControle r) {
        String brut = SoumissionKobo.champ(donnees, r.champ());
        if (brut == null) {
            return Optional.empty();
        }
        JsonNode p = r.parametres();
        if (p.has("index")) {
            String[] parts = brut.trim().split("\\s+");
            int i = p.get("index").asInt();
            if (i >= parts.length) {
                return Optional.empty();
            }
            brut = parts[i];
        }
        BigDecimal v;
        try {
            v = new BigDecimal(brut.trim());
        } catch (NumberFormatException e) {
            return Optional.of(r.libelle() + " : valeur non numérique « " + brut + " »");
        }
        String unite = p.path("unite").asText("");
        String u = unite.isEmpty() ? "" : " " + unite;
        if (p.has("min") && v.compareTo(p.get("min").decimalValue()) < 0) {
            return Optional.of(r.libelle() + " : " + v.stripTrailingZeros().toPlainString() + u
                    + " (minimum attendu " + p.get("min").decimalValue().toPlainString() + u + ")");
        }
        if (p.has("max") && v.compareTo(p.get("max").decimalValue()) > 0) {
            return Optional.of(r.libelle() + " : " + v.stripTrailingZeros().toPlainString() + u
                    + " (maximum attendu " + p.get("max").decimalValue().toPlainString() + u + ")");
        }
        return Optional.empty();
    }

    /** incoherence (durée) : moins de "duree_min_minutes" entre le début et la fin de la saisie. */
    public static Optional<String> dureeTropCourte(OffsetDateTime debut, OffsetDateTime fin, RegleControle r) {
        if (debut == null || fin == null || !r.parametres().has("duree_min_minutes")) {
            return Optional.empty();
        }
        long minutes = Duration.between(debut, fin).toMinutes();
        long min = r.parametres().get("duree_min_minutes").asLong();
        if (minutes < min) {
            return Optional.of(r.libelle() + " : " + minutes + " min (minimum attendu " + min + " min)");
        }
        return Optional.empty();
    }
}
