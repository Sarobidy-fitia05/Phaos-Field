package mg.phaos.field.importation;

import java.util.Map;
import mg.phaos.field.importation.ImportKoboService.FormulaireInconnuException;
import mg.phaos.field.importation.ImportKoboService.ResultatImport;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * POST /api/imports/kobo/{uidFormulaire}           import des nouvelles soumissions
 * POST /api/imports/kobo/{uidFormulaire}?complet=true   relecture complète (les doublons sont ignorés)
 * GET  /api/imports/dernier                         état du dernier import
 * GET  /api/imports?limite=10                       derniers imports (manuels et planifiés)
 */
@RestController
@RequestMapping("/api/imports")
public class ImportController {

    private final ImportKoboService service;

    public ImportController(ImportKoboService service) {
        this.service = service;
    }

    @PostMapping("/kobo/{uidFormulaire}")
    public ResponseEntity<ResultatImport> importer(@PathVariable String uidFormulaire,
                                                   @RequestParam(defaultValue = "false") boolean complet) {
        ResultatImport r = service.importer(uidFormulaire, complet, "manuel");
        return ResponseEntity.status("echec".equals(r.statut()) ? HttpStatus.BAD_GATEWAY : HttpStatus.OK).body(r);
    }

    @GetMapping
    public java.util.List<Map<String, Object>> derniers(@RequestParam(defaultValue = "10") int limite) {
        return service.derniersImports(limite);
    }

    @GetMapping("/dernier")
    public Map<String, Object> dernier() {
        return service.dernierImport();
    }

    @ExceptionHandler(FormulaireInconnuException.class)
    public ResponseEntity<Map<String, String>> formulaireInconnu(FormulaireInconnuException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", e.getMessage()));
    }
}
