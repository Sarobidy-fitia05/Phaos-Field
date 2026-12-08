package mg.phaos.field.export;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Mise en forme du fichier CSV d'export (fonctions pures). */
class FormatCsvTest {

    private static LigneExport ligne(String reference, Map<String, String> reponses) {
        return new LigneExport(reference, "MIS-2026-001", "TNR-001", null, "phaos_enq01", "K-v6",
                "2026-12-02 12:46", "-18.9181", "47.5412", "12", reponses);
    }

    @Test
    void commenceParLeBomPuisLEnTete() {
        String csv = FormatCsv.construire(List.of());
        assertThat(csv).startsWith(FormatCsv.BOM + "reference;mission;site;unite;enqueteur;version;fin_saisie");
    }

    @Test
    void ajouteUneColonneParQuestionDansLOrdreDePremiereApparition() {
        Map<String, String> r1 = new LinkedHashMap<>();
        r1.put("grp/superficie", "2.5");
        Map<String, String> r2 = new LinkedHashMap<>();
        r2.put("grp/eau", "Puits");
        r2.put("grp/superficie", "3");
        assertThat(FormatCsv.questionsDe(List.of(ligne("SOU-1", r1), ligne("SOU-2", r2))))
                .containsExactly("grp/superficie", "grp/eau");
    }

    @Test
    void laisseVideUneQuestionAbsenteDUneLigne() {
        Map<String, String> r1 = Map.of("grp/superficie", "2.5");
        Map<String, String> r2 = Map.of("grp/eau", "Puits");
        String[] lignes = FormatCsv.construire(List.of(ligne("SOU-1", r1), ligne("SOU-2", r2))).split("\r\n");
        assertThat(lignes).hasSize(3);
        assertThat(lignes[1]).endsWith(";2.5;");
        assertThat(lignes[2]).endsWith(";;Puits");
    }

    @Test
    void protegeLesPointsVirgulesEtLesGuillemets() {
        assertThat(FormatCsv.echapper("Borne; publique")).isEqualTo("\"Borne; publique\"");
        assertThat(FormatCsv.echapper("dit \"oui\"")).isEqualTo("\"dit \"\"oui\"\"\"");
        assertThat(FormatCsv.echapper(null)).isEmpty();
    }
}
