package mg.phaos.field.drive;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import mg.phaos.field.commun.ErreurMetier;
import mg.phaos.field.commun.JournalAudit;
import mg.phaos.field.commun.JournalAudit.Evenement;
import mg.phaos.field.config.KoboProperties;
import mg.phaos.field.drive.ArchivageDriveDepot.PhotoAArchiver;
import mg.phaos.field.kobo.KoboClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Copie les photos des soumissions VALIDÉES dans le Google Drive de PHAOS (seulement les photos,
 * pas les réponses du formulaire). Rangement : racine / mission / site / référence de la soumission / photo.
 * <p>
 * Effets de bord, dans cet ordre, photo par photo : 1) téléchargement depuis Kobo ; 2) dépôt dans le Drive ;
 * 3) enregistrement du lien, de la taille et de l'empreinte en base. Une photo en échec n'arrête pas les autres :
 * elle reste « en attente » et sera retentée au passage suivant.
 */
@Service
public class ArchivageDriveService {

    private static final Logger log = LoggerFactory.getLogger(ArchivageDriveService.class);
    private static final String TYPE_PAR_DEFAUT = "image/jpeg";

    /** Résultat d'un passage. Immuable. */
    public record Bilan(int copiees, int echecs, int restantes) {}

    private final DriveProperties props;
    private final ArchivageDriveDepot depot;
    private final GoogleDriveClient drive;
    private final KoboClient kobo;
    private final KoboProperties koboProps;
    private final JournalAudit journal;

    public ArchivageDriveService(DriveProperties props, ArchivageDriveDepot depot, GoogleDriveClient drive,
                                 KoboClient kobo, KoboProperties koboProps, JournalAudit journal) {
        this.props = props;
        this.depot = depot;
        this.drive = drive;
        this.kobo = kobo;
        this.koboProps = koboProps;
        this.journal = journal;
    }

    public boolean actif() {
        return props.actif();
    }

    /** Copie un lot de photos en attente. Refusé si l'archivage n'est pas configuré. */
    public synchronized Bilan archiverEnAttente() {
        exigerConfiguration();
        List<PhotoAArchiver> photos = depot.photosAArchiver(props.lot());
        int copiees = 0;
        for (PhotoAArchiver photo : photos) {
            if (archiver(photo)) {
                copiees++;
            }
        }
        int restantes = ((Number) depot.compteurs().get("en_attente")).intValue();
        return new Bilan(copiees, photos.size() - copiees, restantes);
    }

    public Map<String, Object> etat() {
        Map<String, Object> compteurs = depot.compteurs();
        return Map.of("actif", props.actif(),
                "archivees", compteurs.get("archivees"),
                "en_attente", compteurs.get("en_attente"));
    }

    private void exigerConfiguration() {
        if (!props.actif()) {
            throw ErreurMetier.conflit("Archivage Drive désactivé : renseigner GOOGLE_DRIVE_ACTIF=true sur le serveur");
        }
        if (props.dossierRacine() == null || props.dossierRacine().isBlank()) {
            throw ErreurMetier.conflit("Variable GOOGLE_DRIVE_DOSSIER non renseignée (id du dossier racine dans le Drive)");
        }
    }

    /** Copie une photo ; renvoie false (et trace l'échec) sans lever d'exception. */
    private boolean archiver(PhotoAArchiver photo) {
        try {
            byte[] contenu = kobo.telecharger(photo.urlKobo(), koboProps.baseUrl()).getBody();
            if (contenu == null || contenu.length == 0) {
                throw new IllegalStateException("photo vide renvoyée par Kobo");
            }
            GoogleDriveClient.ElementDrive fichier = drive.deposer(photo.nomFichier(), typeMime(photo), contenu, dossierDe(photo));
            depot.enregistrerCopie(photo.idMedia(), fichier.lien(), contenu.length, sha256(contenu));
            journal.enregistrer(Evenement.reussite("PHOTO_DRIVE", "soumission", photo.idSoumission(),
                    Map.of("photo", photo.nomFichier(), "drive", fichier.id()), null));
            return true;
        } catch (Exception e) {
            log.warn("Photo {} ({}) non copiée dans le Drive : {}", photo.nomFichier(), photo.reference(), e.getMessage());
            journal.enregistrer(Evenement.echec("PHOTO_DRIVE", "soumission", photo.idSoumission(),
                    Map.of("photo", photo.nomFichier(), "erreur", e.getClass().getSimpleName()), null));
            return false;
        }
    }

    /** racine / MIS-2026-001 / TNR-001 / SOU-000012 */
    private String dossierDe(PhotoAArchiver photo) {
        String mission = drive.dossier(photo.mission(), props.dossierRacine());
        String site = drive.dossier(photo.site(), mission);
        return drive.dossier(photo.reference(), site);
    }

    private static String typeMime(PhotoAArchiver photo) {
        return photo.typeMime() == null || photo.typeMime().isBlank() ? TYPE_PAR_DEFAUT : photo.typeMime();
    }

    static String sha256(byte[] contenu) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(contenu));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponible", e);
        }
    }
}
