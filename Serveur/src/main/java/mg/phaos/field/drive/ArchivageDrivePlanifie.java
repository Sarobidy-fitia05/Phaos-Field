package mg.phaos.field.drive;

import java.util.concurrent.TimeUnit;
import mg.phaos.field.drive.ArchivageDriveService.Bilan;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Archivage automatique : toutes les N minutes (10 par défaut), copie dans le Drive les photos
 * des soumissions validées depuis le dernier passage. Actif seulement avec GOOGLE_DRIVE_ACTIF=true.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(prefix = "phaos.drive", name = "actif", havingValue = "true")
public class ArchivageDrivePlanifie {

    private static final Logger log = LoggerFactory.getLogger(ArchivageDrivePlanifie.class);

    private final ArchivageDriveService service;

    public ArchivageDrivePlanifie(ArchivageDriveService service) {
        this.service = service;
    }

    @Scheduled(initialDelay = 2, fixedDelayString = "${phaos.drive.intervalle-minutes:10}", timeUnit = TimeUnit.MINUTES)
    public void archiver() {
        try {
            Bilan bilan = service.archiverEnAttente();
            if (bilan.copiees() + bilan.echecs() > 0) {
                log.info("Archivage Drive : {} photo(s) copiée(s), {} échec(s), {} en attente",
                        bilan.copiees(), bilan.echecs(), bilan.restantes());
            }
        } catch (Exception e) {
            // Drive injoignable ou mal configuré : le passage suivant refera un essai.
            log.warn("Archivage Drive : erreur {}", e.getMessage());
        }
    }
}
