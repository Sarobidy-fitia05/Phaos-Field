package mg.phaos.field.controle;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import mg.phaos.field.controle.ControleService.ResultatControle;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * POST /api/controles/en-attente             contrôle les soumissions encore « collecte »
 * GET  /api/controles/regles                 règles de contrôle
 * GET  /api/controles/soumissions/{id}       anomalies d'une soumission
 * GET  /api/controles/bilan                  soumissions par statut, anomalies ouvertes par règle
 */
@RestController
@RequestMapping("/api/controles")
public class ControleController {

    private final ControleService service;

    public ControleController(ControleService service) {
        this.service = service;
    }

    @PostMapping("/en-attente")
    public List<ResultatControle> controlerEnAttente() {
        return service.controlerEnAttente();
    }

    @GetMapping("/regles")
    public List<Map<String, Object>> regles() {
        return service.regles();
    }

    @GetMapping("/soumissions/{id}")
    public List<Map<String, Object>> anomalies(@PathVariable UUID id) {
        return service.anomaliesDe(id);
    }

    @GetMapping("/bilan")
    public Map<String, Object> bilan() {
        return service.bilan();
    }
}
