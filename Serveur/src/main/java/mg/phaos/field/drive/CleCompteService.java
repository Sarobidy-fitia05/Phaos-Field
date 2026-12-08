package mg.phaos.field.drive;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;

/**
 * Clé d'un compte de service Google (fichier JSON téléchargé depuis la console Google Cloud). Immuable.
 * Le fichier reste sur le serveur, hors de Git ; seul son chemin est configuré.
 */
public record CleCompteService(String email, PrivateKey clePrivee, String adresseJeton) {

    private static final String ADRESSE_JETON_PAR_DEFAUT = "https://oauth2.googleapis.com/token";

    /** Lit et vérifie le fichier de clé ; toute erreur est expliquée sans jamais afficher la clé. */
    public static CleCompteService lire(Path fichier, ObjectMapper json) {
        try {
            JsonNode contenu = json.readTree(Files.readString(fichier));
            exigerCompteDeService(contenu);
            return new CleCompteService(
                    texteObligatoire(contenu, "client_email"),
                    clePriveeDepuisPem(texteObligatoire(contenu, "private_key")),
                    contenu.path("token_uri").asText(ADRESSE_JETON_PAR_DEFAUT));
        } catch (IOException e) {
            throw new IllegalStateException("Fichier de clé Google illisible : " + fichier, e);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("Clé privée du compte de service Google invalide (" + fichier + ")", e);
        }
    }

    private static void exigerCompteDeService(JsonNode contenu) {
        if (!"service_account".equals(contenu.path("type").asText())) {
            throw new IllegalStateException("Le fichier de clé Google doit être celui d'un compte de service (type service_account)");
        }
    }

    private static String texteObligatoire(JsonNode contenu, String champ) {
        String valeur = contenu.path(champ).asText("");
        if (valeur.isBlank()) {
            throw new IllegalStateException("Champ « " + champ + " » absent du fichier de clé Google");
        }
        return valeur;
    }

    /** Convertit la clé « -----BEGIN PRIVATE KEY----- … » (PKCS#8) en clé RSA utilisable par Java. */
    static PrivateKey clePriveeDepuisPem(String pem) throws GeneralSecurityException {
        String base64 = pem
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s", "");
        byte[] octets = Base64.getDecoder().decode(base64);
        return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(octets));
    }
}
