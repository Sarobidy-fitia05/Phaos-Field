package mg.phaos.field.formulaire;

import java.util.List;
import java.util.Map;
import mg.phaos.field.formulaire.FormulaireService.FormulaireEnregistre;
import mg.phaos.field.formulaire.FormulaireService.NouveauFormulaire;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET  /api/formulaires     formulaires enregistrés dans PHAOS FIELD
 * POST /api/formulaires     {"uid","code","titre","typeMission"} : enregistrer un formulaire déployé dans Kobo
 */
@RestController
@RequestMapping("/api/formulaires")
public class FormulaireController {

    private final FormulaireService service;

    public FormulaireController(FormulaireService service) {
        this.service = service;
    }

    @GetMapping
    public List<Map<String, Object>> liste() {
        return service.liste();
    }

    @PostMapping
    public FormulaireEnregistre enregistrer(@RequestBody NouveauFormulaire demande, Authentication auth) {
        return service.enregistrer(demande, auth.getName());
    }
}
