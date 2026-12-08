package mg.phaos.field.drive;

import java.util.Map;
import mg.phaos.field.drive.ArchivageDriveService.Bilan;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET  /api/drive        : état de l'archivage (actif, photos copiées, photos en attente).
 * POST /api/drive/archiver : copie tout de suite un lot de photos en attente (sans corps JSON).
 */
@RestController
public class DriveController {

    private final ArchivageDriveService service;

    public DriveController(ArchivageDriveService service) {
        this.service = service;
    }

    @GetMapping("/api/drive")
    public Map<String, Object> etat() {
        return service.etat();
    }

    @PostMapping("/api/drive/archiver")
    public Bilan archiver() {
        return service.archiverEnAttente();
    }
}
