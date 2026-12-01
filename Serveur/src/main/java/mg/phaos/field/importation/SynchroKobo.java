package mg.phaos.field.importation;

import java.util.List;
import java.util.concurrent.TimeUnit;
import mg.phaos.field.importation.ImportKoboService.ResultatImport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Process P1, étape 2 : synchronisation automatique.
 * Toutes les N minutes (15 par défaut), importe les nouvelles soumissions de chaque formulaire
 * enregistré dans phaos.formulaire. Un échec (Kobo injoignable, jeton refusé) est journalisé
 * par l'import ; le cycle suivant refait simplement un essai.
 * Désactivable avec la variable d'environnement KOBO_SYNCHRO_ACTIVE=false.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(prefix = "kobo.synchro", name = "active", havingValue = "true", matchIfMissing = true)
public class SynchroKobo {

    private static final Logger log = LoggerFactory.getLogger(SynchroKobo.class);

    private final ImportKoboService service;
    private final JdbcTemplate jdbc;

    public SynchroKobo(ImportKoboService service, JdbcTemplate jdbc) {
        this.service = service;
        this.jdbc = jdbc;
    }

    @Scheduled(initialDelayString = "${kobo.synchro.premier-delai-minutes:1}",
               fixedDelayString = "${kobo.synchro.intervalle-minutes:15}",
               timeUnit = TimeUnit.MINUTES)
    public void synchroniser() {
        List<String> formulaires = jdbc.queryForList(
                "SELECT uid_asset_kobo FROM phaos.formulaire WHERE uid_asset_kobo NOT LIKE 'UID\\_%' ORDER BY code_formulaire",
                String.class);
        if (formulaires.isEmpty()) {
            log.info("Synchronisation Kobo : aucun formulaire enregistré dans phaos.formulaire");
            return;
        }
        for (String uid : formulaires) {
            try {
                ResultatImport r = service.importer(uid, false, "planifie");
                log.info("Synchronisation Kobo {} : {} ({} nouvelles, {} doublons, {} rejetées)",
                        uid, r.statut(), r.nouvelles(), r.doublons(), r.rejetees());
            } catch (Exception e) {
                // Une erreur sur un formulaire ne bloque pas les autres ni le cycle suivant.
                log.warn("Synchronisation Kobo {} : erreur {}", uid, e.getClass().getSimpleName(), e);
            }
        }
    }
}
