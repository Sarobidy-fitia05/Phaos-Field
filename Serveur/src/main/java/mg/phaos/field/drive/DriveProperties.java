package mg.phaos.field.drive;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Paramètres de l'archivage des photos dans le Google Drive de PHAOS, lus depuis les variables d'environnement.
 * Aucun secret ici : {@code fichierCle} est seulement le CHEMIN du fichier de clé du compte de service,
 * rangé sur le serveur hors du dépôt Git.
 *
 * @param actif             false par défaut : rien n'est envoyé tant que le Drive n'est pas configuré
 * @param dossierRacine     identifiant du dossier « PHAOS FIELD – Photos » dans le Drive partagé de PHAOS
 * @param fichierCle        chemin du fichier JSON de la clé du compte de service Google
 * @param intervalleMinutes délai entre deux passages de l'archivage automatique
 * @param lot               nombre maximum de photos envoyées par passage
 */
@ConfigurationProperties(prefix = "phaos.drive")
public record DriveProperties(boolean actif, String dossierRacine, String fichierCle,
                              int intervalleMinutes, int lot) {

    public DriveProperties {
        intervalleMinutes = intervalleMinutes > 0 ? intervalleMinutes : 10;
        lot = lot > 0 ? lot : 50;
    }
}
