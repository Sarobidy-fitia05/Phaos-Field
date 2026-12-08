package mg.phaos.field.sante;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import mg.phaos.field.kobo.KoboClient;
import mg.phaos.field.kobo.KoboCompte;
import mg.phaos.field.kobo.KoboFormulaire;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

/** Vérifications de démarrage : base Neon et API Kobo. Aucun secret n'est renvoyé. */
@RestController
@RequestMapping("/api")
public class SanteController {

    private static final Logger log = LoggerFactory.getLogger(SanteController.class);
    private final JdbcTemplate jdbc;
    private final KoboClient kobo;

    public SanteController(JdbcTemplate jdbc, KoboClient kobo) {
        this.jdbc = jdbc;
        this.kobo = kobo;
    }

    @GetMapping("/sante")
    public ResponseEntity<Map<String, Object>> sante() {
        Map<String, Object> rep = new LinkedHashMap<>();
        rep.put("base", verifierBase());
        rep.put("kobo", verifierKobo());
        boolean ok = "ok".equals(((Map<?, ?>) rep.get("base")).get("etat"))
                && "ok".equals(((Map<?, ?>) rep.get("kobo")).get("etat"));
        rep.put("etat_global", ok ? "ok" : "erreur");
        return ResponseEntity.status(ok ? 200 : 503).body(rep);
    }

    @GetMapping("/kobo/formulaires")
    public List<KoboFormulaire> formulairesKobo() {
        return kobo.formulaires();
    }

    private Map<String, Object> verifierBase() {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Integer tables = jdbc.queryForObject(
                    "SELECT count(*) FROM information_schema.tables WHERE table_schema = 'phaos'", Integer.class);
            Integer roles = jdbc.queryForObject("SELECT count(*) FROM phaos.role", Integer.class);
            r.put("etat", tables != null && tables == 25 ? "ok" : "erreur");
            r.put("tables_phaos", tables);
            r.put("roles", roles);
            if (tables == null || tables != 25) {
                r.put("message", "25 tables attendues dans le schéma phaos : exécuter PHAOS_FIELD_MPD_v1.sql sur Neon");
            }
        } catch (Exception e) {
            log.warn("Base injoignable : {}", e.getMessage());
            r.put("etat", "erreur");
            r.put("message", "Connexion à la base impossible : vérifier DB_URL, DB_USER et DB_PASSWORD");
        }
        return r;
    }

    private Map<String, Object> verifierKobo() {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            KoboCompte compte = kobo.compteCourant();
            if (!compte.jetonValide()) {
                r.put("etat", "erreur");
                r.put("message", "Jeton Kobo refusé ou absent : vérifier KOBO_TOKEN");
                return r;
            }
            r.put("etat", "ok");
            r.put("compte", compte.nomUtilisateur());
            r.put("formulaires", kobo.formulaires().size());
        } catch (RestClientResponseException e) {
            // Kobo a répondu, mais avec une erreur HTTP (401 jeton refusé, 404 mauvaise adresse...)
            log.warn("API Kobo : réponse HTTP {}", e.getStatusCode().value());
            r.put("etat", "erreur");
            r.put("cause", "HTTP " + e.getStatusCode().value());
            r.put("message", e.getStatusCode().value() == 401 || e.getStatusCode().value() == 403
                    ? "Jeton Kobo refusé : vérifier KOBO_TOKEN (le jeton seul, sans « Token » devant)"
                    : "Adresse Kobo incorrecte : vérifier KOBO_BASE_URL (sans / à la fin)");
        } catch (ResourceAccessException e) {
            // Kobo n'a pas répondu : réseau, proxy, certificat ou délai dépassé
            log.warn("API Kobo injoignable : {}", e.getMostSpecificCause().getClass().getSimpleName());
            r.put("etat", "erreur");
            r.put("cause", e.getMostSpecificCause().getClass().getSimpleName());
            r.put("message", "Kobo injoignable depuis Java : vérifier la connexion, un proxy ou un antivirus");
        } catch (Exception e) {
            log.warn("API Kobo : erreur {}", e.getClass().getSimpleName(), e);
            r.put("etat", "erreur");
            r.put("cause", e.getClass().getSimpleName());
            r.put("message", "Erreur inattendue en lisant la réponse de Kobo");
        }
        return r;
    }
}
