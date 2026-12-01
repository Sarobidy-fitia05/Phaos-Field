package mg.phaos.field.kobo;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class KoboCompteTest {

    private final ObjectMapper json = new ObjectMapper();

    @Test
    void jetonValideQuandUnCompteEstRenvoye() throws Exception {
        KoboCompte c = KoboCompte.depuis(json.readTree("{\"username\":\"didy05\"}"));
        assertThat(c.jetonValide()).isTrue();
        assertThat(c.nomUtilisateur()).isEqualTo("didy05");
    }

    @Test
    void jetonInvalideQuandAucunCompte() throws Exception {
        assertThat(KoboCompte.depuis(json.readTree("{}")).jetonValide()).isFalse();
        assertThat(KoboCompte.depuis(json.readTree("{\"username\":\"AnonymousUser\"}")).jetonValide()).isFalse();
        assertThat(KoboCompte.depuis(null).jetonValide()).isFalse();
    }

    @Test
    void formulaireLuDepuisLeJsonKobo() throws Exception {
        KoboFormulaire f = KoboFormulaire.depuis(json.readTree(
                "{\"uid\":\"aG2X4e66sQZQC7LHNijRSg\",\"name\":\"Test\",\"deployment__active\":true,\"deployment__submission_count\":3}"));
        assertThat(f.uid()).isEqualTo("aG2X4e66sQZQC7LHNijRSg");
        assertThat(f.deploye()).isTrue();
        assertThat(f.nombreSoumissions()).isEqualTo(3);
    }
}
