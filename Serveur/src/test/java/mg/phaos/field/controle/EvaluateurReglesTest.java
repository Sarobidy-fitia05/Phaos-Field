package mg.phaos.field.controle;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;

/** Règles de contrôle qui se vérifient sur la soumission seule (sans base de données). */
class EvaluateurReglesTest {

    private final ObjectMapper json = new ObjectMapper();

    private JsonNode soumission(String contenu) throws Exception {
        return json.readTree(contenu);
    }

    private RegleControle regle(String type, String champ, String parametres) throws Exception {
        return new RegleControle(null, "QC-TEST", "Règle de test", type, champ,
                parametres == null ? json.createObjectNode() : json.readTree(parametres), "mineure");
    }

    @Test
    void champManquantSignaleUneQuestionSansReponse() throws Exception {
        JsonNode s = soumission("{\"grp_localisation/photo_site\":\"a.jpg\"}");
        assertThat(EvaluateurRegles.champManquant(s, regle("champ_manquant", "photo_site_2", null))).isPresent();
    }

    @Test
    void champManquantTrouveUneQuestionRangeeDansUnGroupe() throws Exception {
        JsonNode s = soumission("{\"grp_localisation/photo_site\":\"a.jpg\"}");
        assertThat(EvaluateurRegles.champManquant(s, regle("champ_manquant", "photo_site", null))).isEmpty();
    }

    @Test
    void horsPlageLitLaPrecisionDansUnPointGps() throws Exception {
        JsonNode s = soumission("{\"grp_localisation/gps_site\":\"-18.91 47.53 1280 24.0\"}");
        RegleControle precision = regle("hors_plage", "gps_site", "{\"index\":3,\"max\":15,\"unite\":\"m\"}");
        assertThat(EvaluateurRegles.horsPlage(s, precision)).hasValueSatisfying(d -> assertThat(d).contains("24 m"));
    }

    @Test
    void horsPlageAccepteUneValeurDansLaPlage() throws Exception {
        JsonNode s = soumission("{\"distance_village_m\":\"1200\"}");
        assertThat(EvaluateurRegles.horsPlage(s, regle("hors_plage", "distance_village_m", "{\"max\":20000}"))).isEmpty();
    }

    @Test
    void horsPlageIgnoreUneQuestionSansReponse() throws Exception {
        JsonNode s = soumission("{}");
        assertThat(EvaluateurRegles.horsPlage(s, regle("hors_plage", "distance_village_m", "{\"max\":20000}"))).isEmpty();
    }

    @Test
    void horsPlageSignaleUneValeurNonNumerique() throws Exception {
        JsonNode s = soumission("{\"distance_village_m\":\"loin\"}");
        assertThat(EvaluateurRegles.horsPlage(s, regle("hors_plage", "distance_village_m", "{\"max\":20000}")))
                .hasValueSatisfying(d -> assertThat(d).contains("non numérique"));
    }

    @Test
    void dureeTropCourteSignaleUneSaisieDeQuatreMinutes() throws Exception {
        OffsetDateTime debut = OffsetDateTime.parse("2026-12-02T09:00:00+03:00");
        RegleControle duree = regle("incoherence", null, "{\"duree_min_minutes\":10}");
        assertThat(EvaluateurRegles.dureeTropCourte(debut, debut.plusMinutes(4), duree))
                .hasValueSatisfying(d -> assertThat(d).contains("4 min"));
    }

    @Test
    void dureeSuffisanteNeDonneAucuneAnomalie() throws Exception {
        OffsetDateTime debut = OffsetDateTime.parse("2026-12-02T09:00:00+03:00");
        RegleControle duree = regle("incoherence", null, "{\"duree_min_minutes\":10}");
        assertThat(EvaluateurRegles.dureeTropCourte(debut, debut.plusMinutes(40), duree)).isEmpty();
    }
}
