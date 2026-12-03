package mg.phaos.field.media;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import mg.phaos.field.config.KoboProperties;
import mg.phaos.field.kobo.KoboClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET /api/medias/{id} : la photo d'une soumission.
 * Les photos restent sur le serveur Kobo (MVP) ; le backend les récupère avec le jeton, qui n'est donc
 * jamais envoyé au navigateur.
 */
@RestController
public class MediaController {

    private static final Logger log = LoggerFactory.getLogger(MediaController.class);

    private final JdbcTemplate jdbc;
    private final KoboClient kobo;
    private final KoboProperties props;

    public MediaController(JdbcTemplate jdbc, KoboClient kobo, KoboProperties props) {
        this.jdbc = jdbc;
        this.kobo = kobo;
        this.props = props;
    }

    @GetMapping("/api/medias/{id}")
    public ResponseEntity<?> media(@PathVariable UUID id) {
        List<Map<String, Object>> l = jdbc.queryForList(
                "SELECT url_kobo, type_mime FROM phaos.media WHERE id_media = ?", id);
        if (l.isEmpty() || l.get(0).get("url_kobo") == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "Photo introuvable : " + id));
        }
        try {
            ResponseEntity<byte[]> r = kobo.telecharger((String) l.get(0).get("url_kobo"), props.baseUrl());
            String type = (String) l.get(0).get("type_mime");
            MediaType mt = type != null ? MediaType.parseMediaType(type)
                    : r.getHeaders().getContentType() != null ? r.getHeaders().getContentType()
                    : MediaType.APPLICATION_OCTET_STREAM;
            return ResponseEntity.ok().contentType(mt)
                    .cacheControl(CacheControl.maxAge(java.time.Duration.ofHours(1)).cachePrivate())
                    .body(r.getBody());
        } catch (Exception e) {
            log.warn("Photo {} non récupérée depuis Kobo : {}", id, e.getMessage());
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(Map.of("message", "Photo non récupérée depuis Kobo : " + e.getClass().getSimpleName()));
        }
    }
}
