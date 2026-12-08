package mg.phaos.field.importation;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** Lecture d'une soumission telle que l'API Kobo v2 la renvoie. */
class SoumissionKoboTest {

    private final ObjectMapper json = new ObjectMapper();

    private static final String SOUMISSION_PILOTE = """
            {"_id":893193801,"meta/instanceID":"uuid:abc-123","__version__":"vNRSbnkkbJWzRUPN5ZTpDv",
             "grp_identification/code_mission":"MIS-2026-001","grp_identification/code_site":"TNR-001",
             "start":"2026-11-21T09:42:10.123+03:00","end":"2026-11-21T10:30:00.000+03:00",
             "_submission_time":"2026-11-21T15:05:00","_submitted_by":"didy05",
             "_geolocation":[-18.9371321,47.567075],"grp_localisation/gps_site":"-18.9371321 47.567075 1258.9 20.0",
             "_attachments":[{"download_url":"https://kf.kobotoolbox.org/x","mimetype":"image/jpeg",
               "filename":"didy05/attachments/a/b/photo1.jpg","question_xpath":"grp_localisation/photo_site"}]}
            """;

    @Test
    void litLesIdentifiantsEtLeRattachement() throws Exception {
        SoumissionKobo s = SoumissionKobo.depuis(json.readTree(SOUMISSION_PILOTE));
        assertThat(s.instanceId()).isEqualTo("uuid:abc-123");
        assertThat(s.idKobo()).isEqualTo(893193801L);
        assertThat(s.codeMission()).isEqualTo("MIS-2026-001");
        assertThat(s.codeSite()).isEqualTo("TNR-001");
        assertThat(s.compteKobo()).isEqualTo("didy05");
    }

    @Test
    void litLaPositionEtLaPrecisionGps() throws Exception {
        SoumissionKobo s = SoumissionKobo.depuis(json.readTree(SOUMISSION_PILOTE));
        assertThat(s.latitude()).isEqualByComparingTo(new BigDecimal("-18.9371321"));
        assertThat(s.precisionGps()).isEqualByComparingTo(new BigDecimal("20.0"));
    }

    @Test
    void litLaDateDeKoboCommeUneHeureUtc() throws Exception {
        SoumissionKobo s = SoumissionKobo.depuis(json.readTree(SOUMISSION_PILOTE));
        assertThat(s.dateSoumissionKobo().getOffset().getTotalSeconds()).isZero();
        assertThat(s.dateSoumissionKobo().getHour()).isEqualTo(15);
    }

    @Test
    void litLesPhotosSansLeurChemin() throws Exception {
        SoumissionKobo s = SoumissionKobo.depuis(json.readTree(SOUMISSION_PILOTE));
        assertThat(s.pieces()).hasSize(1);
        SoumissionKobo.Piece photo = s.pieces().get(0);
        assertThat(photo.nomFichier()).isEqualTo("photo1.jpg");
        assertThat(photo.champ()).isEqualTo("grp_localisation/photo_site");
    }

    @Test
    void utiliseUuidQuandInstanceIdEstAbsent() throws Exception {
        SoumissionKobo s = SoumissionKobo.depuis(json.readTree("{\"_id\":1,\"_uuid\":\"u1\",\"_geolocation\":[null,null]}"));
        assertThat(s.instanceId()).isEqualTo("uuid:u1");
        assertThat(s.latitude()).isNull();
        assertThat(s.codeMission()).isNull();
    }
}
