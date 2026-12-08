package mg.phaos.field.export;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Une soumission validée, prête à être écrite dans le fichier d'export. Immuable.
 * @param reponses question → valeur (la valeur corrigée si elle existe, sinon la valeur reçue de Kobo), dans l'ordre du formulaire
 */
public record LigneExport(String reference, String mission, String site, String unite, String enqueteur,
                          String version, String finSaisie, String latitude, String longitude, String precisionGps,
                          Map<String, String> reponses) {

    public LigneExport {
        reponses = Collections.unmodifiableMap(new LinkedHashMap<>(reponses));
    }
}
