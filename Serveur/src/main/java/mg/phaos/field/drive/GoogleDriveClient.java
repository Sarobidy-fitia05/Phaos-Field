package mg.phaos.field.drive;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.Signature;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Accès minimal à l'API Google Drive v3 avec un compte de service (sans bibliothèque Google) :
 * obtenir un jeton, trouver ou créer un dossier, déposer un fichier.
 * Le compte de service doit être membre (« Gestionnaire de contenu ») du Drive partagé de PHAOS :
 * un compte de service n'a pas d'espace de stockage personnel.
 */
@Component
public class GoogleDriveClient {

    static final String PORTEE_DRIVE = "https://www.googleapis.com/auth/drive";
    private static final String TYPE_DOSSIER = "application/vnd.google-apps.folder";
    private static final long MARGE_EXPIRATION_SECONDES = 60;

    /** Un fichier ou dossier du Drive. Immuable. */
    public record ElementDrive(String id, String lien) {}

    /** Jeton d'accès et sa date d'expiration. Immuable. */
    private record JetonAcces(String valeur, Instant expireA) {
        boolean encoreValide(Instant maintenant) {
            return maintenant.isBefore(expireA.minusSeconds(MARGE_EXPIRATION_SECONDES));
        }
    }

    private final DriveProperties props;
    private final ObjectMapper json;
    private final RestClient http = RestClient.builder().requestFactory(new JdkClientHttpRequestFactory()).build();

    /** Dossiers déjà trouvés ou créés : clé « idParent/nom » → id. Évite une recherche par photo. */
    private final Map<String, String> dossiersConnus = new ConcurrentHashMap<>();

    private volatile CleCompteService cle;
    private volatile JetonAcces jeton;

    public GoogleDriveClient(DriveProperties props, ObjectMapper json) {
        this.props = props;
        this.json = json;
    }

    // ------------------------------------------------------------------ dossiers

    /** Renvoie l'id du dossier {@code nom} dans {@code idParent}, en le créant s'il n'existe pas. */
    public String dossier(String nom, String idParent) {
        return dossiersConnus.computeIfAbsent(idParent + "/" + nom, k -> chercher(nom, idParent, true)
                .map(ElementDrive::id)
                .orElseGet(() -> creerDossier(nom, idParent)));
    }

    private String creerDossier(String nom, String idParent) {
        JsonNode reponse = http.post()
                .uri("https://www.googleapis.com/drive/v3/files?supportsAllDrives=true&fields=id")
                .header("Authorization", "Bearer " + jetonValide())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("name", nom, "mimeType", TYPE_DOSSIER, "parents", List.of(idParent)))
                .retrieve().body(JsonNode.class);
        return reponse.path("id").asText();
    }

    // ------------------------------------------------------------------ fichiers

    /**
     * Dépose un fichier dans un dossier. Si un fichier du même nom y est déjà (envoi précédent interrompu
     * avant l'enregistrement en base), il est réutilisé : un nouvel essai ne crée jamais de doublon.
     */
    public ElementDrive deposer(String nom, String typeMime, byte[] contenu, String idDossier) {
        return chercher(nom, idDossier, false).orElseGet(() -> envoyer(nom, typeMime, contenu, idDossier));
    }

    private ElementDrive envoyer(String nom, String typeMime, byte[] contenu, String idDossier) {
        String separateur = "phaos-" + UUID.randomUUID();
        byte[] corps = corpsMultipart(separateur, nom, typeMime, contenu, idDossier);
        JsonNode reponse = http.post()
                .uri("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&supportsAllDrives=true&fields=id,webViewLink")
                .header("Authorization", "Bearer " + jetonValide())
                .contentType(MediaType.parseMediaType("multipart/related; boundary=" + separateur))
                .body(corps)
                .retrieve().body(JsonNode.class);
        return new ElementDrive(reponse.path("id").asText(), reponse.path("webViewLink").asText());
    }

    /** Corps « multipart/related » : description du fichier (JSON) puis son contenu. */
    private byte[] corpsMultipart(String separateur, String nom, String typeMime, byte[] contenu, String idDossier) {
        try {
            String description = json.writeValueAsString(Map.of("name", nom, "parents", List.of(idDossier)));
            ByteArrayOutputStream corps = new ByteArrayOutputStream(contenu.length + 512);
            corps.writeBytes(("--" + separateur + "\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n"
                    + description + "\r\n--" + separateur + "\r\nContent-Type: " + typeMime + "\r\n\r\n")
                    .getBytes(StandardCharsets.UTF_8));
            corps.writeBytes(contenu);
            corps.writeBytes(("\r\n--" + separateur + "--\r\n").getBytes(StandardCharsets.UTF_8));
            return corps.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("Préparation de l'envoi vers le Drive impossible", e);
        }
    }

    private Optional<ElementDrive> chercher(String nom, String idParent, boolean dossier) {
        String requete = "name = '" + echapper(nom) + "' and '" + echapper(idParent) + "' in parents and trashed = false"
                + (dossier ? " and mimeType = '" + TYPE_DOSSIER + "'" : "");
        JsonNode reponse = http.get()
                .uri("https://www.googleapis.com/drive/v3/files?q={q}&fields={f}&supportsAllDrives=true"
                        + "&includeItemsFromAllDrives=true&corpora=allDrives", requete, "files(id,webViewLink)")
                .header("Authorization", "Bearer " + jetonValide())
                .retrieve().body(JsonNode.class);
        JsonNode trouves = reponse.path("files");
        return trouves.isEmpty()
                ? Optional.empty()
                : Optional.of(new ElementDrive(trouves.get(0).path("id").asText(), trouves.get(0).path("webViewLink").asText()));
    }

    /** Les apostrophes et barres obliques inverses doivent être échappées dans une requête Drive. */
    static String echapper(String texte) {
        return texte.replace("\\", "\\\\").replace("'", "\\'");
    }

    // ------------------------------------------------------------------ authentification

    private synchronized String jetonValide() {
        Instant maintenant = Instant.now();
        if (jeton == null || !jeton.encoreValide(maintenant)) {
            jeton = demanderJeton(cleChargee(), maintenant);
        }
        return jeton.valeur();
    }

    private CleCompteService cleChargee() {
        if (cle == null) {
            if (props.fichierCle() == null || props.fichierCle().isBlank()) {
                throw new IllegalStateException("Variable GOOGLE_DRIVE_FICHIER_CLE non renseignée");
            }
            cle = CleCompteService.lire(Path.of(props.fichierCle()), json);
        }
        return cle;
    }

    private JetonAcces demanderJeton(CleCompteService compte, Instant maintenant) {
        String formulaire = "grant_type=" + URLEncoder.encode("urn:ietf:params:oauth:grant-type:jwt-bearer", StandardCharsets.UTF_8)
                + "&assertion=" + URLEncoder.encode(assertionSignee(compte, maintenant, json), StandardCharsets.UTF_8);
        JsonNode reponse = http.post().uri(compte.adresseJeton())
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(formulaire)
                .retrieve().body(JsonNode.class);
        return new JetonAcces(reponse.path("access_token").asText(),
                maintenant.plusSeconds(reponse.path("expires_in").asLong(3600)));
    }

    /** Assertion JWT signée RS256 qui prouve l'identité du compte de service (valable 1 heure). */
    static String assertionSignee(CleCompteService compte, Instant maintenant, ObjectMapper json) {
        try {
            String entete = base64Url(json.writeValueAsBytes(Map.of("alg", "RS256", "typ", "JWT")));
            String contenu = base64Url(json.writeValueAsBytes(Map.of(
                    "iss", compte.email(),
                    "scope", PORTEE_DRIVE,
                    "aud", compte.adresseJeton(),
                    "iat", maintenant.getEpochSecond(),
                    "exp", maintenant.plusSeconds(3600).getEpochSecond())));
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initSign(compte.clePrivee());
            signature.update((entete + "." + contenu).getBytes(StandardCharsets.US_ASCII));
            return entete + "." + contenu + "." + base64Url(signature.sign());
        } catch (GeneralSecurityException | com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Signature de l'assertion Google impossible", e);
        }
    }

    private static String base64Url(byte[] octets) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(octets);
    }
}
