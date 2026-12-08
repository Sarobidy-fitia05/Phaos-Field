package mg.phaos.field.drive;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Accès SQL de l'archivage des photos dans le Drive. Aucune règle métier ici. */
@Repository
public class ArchivageDriveDepot {

    /** Une photo d'une soumission validée, pas encore copiée dans le Drive. Immuable. */
    public record PhotoAArchiver(UUID idMedia, UUID idSoumission, String nomFichier, String typeMime, String urlKobo,
                                 String mission, String site, String reference) {}

    /** Photos (images) des soumissions VALIDÉES, sans copie dans le Drive. */
    private static final String SQL_PHOTOS_A_ARCHIVER = """
            SELECT m.id_media, s.id_soumission, m.nom_fichier, m.type_mime, m.url_kobo,
                   mi.code_mission, si.code_site, COALESCE(s.reference, s.instance_id) AS reference
            FROM phaos.media m
            JOIN phaos.soumission s ON s.id_soumission = m.id_soumission
            JOIN phaos.mission mi   ON mi.id_mission = s.id_mission
            JOIN phaos.site si      ON si.id_site = s.id_site
            WHERE s.statut = 'valide'
              AND m.chemin_stockage IS NULL
              AND m.url_kobo IS NOT NULL
              AND (m.type_mime LIKE 'image/%' OR m.nom_fichier ~* '\\.(jpe?g|png|heic|webp)$')
            ORDER BY s.date_reception, m.nom_fichier
            LIMIT ?""";

    private final JdbcTemplate jdbc;

    public ArchivageDriveDepot(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<PhotoAArchiver> photosAArchiver(int limite) {
        return jdbc.query(SQL_PHOTOS_A_ARCHIVER, (rs, i) -> new PhotoAArchiver(
                rs.getObject("id_media", UUID.class), rs.getObject("id_soumission", UUID.class),
                rs.getString("nom_fichier"), rs.getString("type_mime"), rs.getString("url_kobo"),
                rs.getString("code_mission"), rs.getString("code_site"), rs.getString("reference")), limite);
    }

    /** Enregistre la copie : lien du Drive, taille et empreinte SHA-256 (preuve que le fichier n'a pas changé). */
    public void enregistrerCopie(UUID idMedia, String lienDrive, long taille, String sha256) {
        jdbc.update("""
                UPDATE phaos.media SET chemin_stockage = ?, taille_octets = ?, empreinte_sha256 = ?
                WHERE id_media = ? AND chemin_stockage IS NULL""", lienDrive, taille, sha256, idMedia);
    }

    /** Compteurs pour l'écran « Imports et règles » : photos copiées et photos en attente. */
    public Map<String, Object> compteurs() {
        return jdbc.queryForMap("""
                SELECT count(*) FILTER (WHERE m.chemin_stockage IS NOT NULL) AS archivees,
                       count(*) FILTER (WHERE m.chemin_stockage IS NULL AND s.statut = 'valide'
                                        AND (m.type_mime LIKE 'image/%' OR m.nom_fichier ~* '\\.(jpe?g|png|heic|webp)$')) AS en_attente
                FROM phaos.media m JOIN phaos.soumission s ON s.id_soumission = m.id_soumission""");
    }
}
