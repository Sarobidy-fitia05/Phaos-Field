package mg.phaos.field.drive;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Instant;
import java.util.Base64;
import org.junit.jupiter.api.Test;

/** Fonctions pures de l'archivage Drive : clé, assertion signée, échappement, empreinte. */
class DriveOutilsTest {

    private final ObjectMapper json = new ObjectMapper();

    private static KeyPair paireRsa() throws Exception {
        KeyPairGenerator generateur = KeyPairGenerator.getInstance("RSA");
        generateur.initialize(2048);
        return generateur.generateKeyPair();
    }

    private static String enPem(KeyPair paire) {
        return "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(paire.getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----\n";
    }

    @Test
    void litLaClePriveeAuFormatPemDuFichierGoogle() throws Exception {
        KeyPair paire = paireRsa();
        assertThat(CleCompteService.clePriveeDepuisPem(enPem(paire)).getEncoded().length)
                .isEqualTo(paire.getPrivate().getEncoded().length);
    }

    @Test
    void lAssertionEstSigneeEtContientLeCompteEtLaPorteeDrive() throws Exception {
        KeyPair paire = paireRsa();
        CleCompteService compte = new CleCompteService("phaos-field@projet.iam.gserviceaccount.com",
                paire.getPrivate(), "https://oauth2.googleapis.com/token");
        Instant maintenant = Instant.parse("2026-12-07T10:00:00Z");

        String[] parties = GoogleDriveClient.assertionSignee(compte, maintenant, json).split("\\.");
        JsonNode contenu = json.readTree(Base64.getUrlDecoder().decode(parties[1]));
        Signature verification = Signature.getInstance("SHA256withRSA");
        verification.initVerify(paire.getPublic());
        verification.update((parties[0] + "." + parties[1]).getBytes(StandardCharsets.US_ASCII));

        assertThat(parties).hasSize(3);
        assertThat(contenu.path("iss").asText()).isEqualTo("phaos-field@projet.iam.gserviceaccount.com");
        assertThat(contenu.path("scope").asText()).isEqualTo(GoogleDriveClient.PORTEE_DRIVE);
        assertThat(contenu.path("exp").asLong() - contenu.path("iat").asLong()).isEqualTo(3600L);
        assertThat(verification.verify(Base64.getUrlDecoder().decode(parties[2]))).isTrue();
    }

    @Test
    void echappeLesApostrophesDansLesRequetesDrive() {
        assertThat(GoogleDriveClient.echapper("photo_d'eau.jpg")).isEqualTo("photo_d\\'eau.jpg");
    }

    @Test
    void empreinteSha256EnHexadecimal() {
        assertThat(ArchivageDriveService.sha256("abc".getBytes(StandardCharsets.UTF_8)))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }
}
