package mg.phaos.field.mission;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Règles de nommage du référentiel (dossier de conception). */
class CodesReferentielTest {

    @Test
    void numeroteLesProjetsEtLesMissionsSurTroisChiffres() {
        assertThat(CodesReferentiel.codeProjet(2026, 1)).isEqualTo("PRJ-2026-001");
        assertThat(CodesReferentiel.codeMission(2026, 12)).isEqualTo("MIS-2026-012");
    }

    @Test
    void numeroteLesEquipesSurDeuxChiffres() {
        assertThat(CodesReferentiel.codeEquipe(3)).isEqualTo("EQ-03");
    }

    @Test
    void accepteUnCodeDeSiteAuFormatVilleNumero() {
        assertThat(CodesReferentiel.codeSiteValide("TNR-001")).isTrue();
    }

    @Test
    void refuseUnCodeDeSiteMalForme() {
        assertThat(CodesReferentiel.codeSiteValide("tnr-1")).isFalse();
        assertThat(CodesReferentiel.codeSiteValide("TNR001")).isFalse();
        assertThat(CodesReferentiel.codeSiteValide(null)).isFalse();
    }
}
