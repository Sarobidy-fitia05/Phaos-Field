package mg.phaos.field.commun;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * Traitement des erreurs en un seul endroit, pour toute l'API : chaque réponse d'erreur a la même forme
 * {"message": "..."}, compréhensible par l'utilisateur, et aucune erreur interne ne montre de détail technique.
 */
@RestControllerAdvice
public class GestionnaireErreurs {

    private static final Logger log = LoggerFactory.getLogger(GestionnaireErreurs.class);

    @ExceptionHandler(ErreurMetier.class)
    public ResponseEntity<Map<String, String>> refusMetier(ErreurMetier e) {
        return reponse(e.statut(), e.getMessage());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>> corpsIllisible(HttpMessageNotReadableException e) {
        return reponse(HttpStatus.BAD_REQUEST, "Corps JSON absent ou mal formé : vérifier l'onglet Body (raw, JSON)");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, String>> parametreInvalide(MethodArgumentTypeMismatchException e) {
        return reponse(HttpStatus.BAD_REQUEST, "Valeur invalide pour « " + e.getName() + " » : " + e.getValue());
    }

    /**
     * Toute autre erreur. Celles déjà prévues par Spring (page introuvable, méthode non permise…) gardent
     * leur code HTTP ; une erreur imprévue est détaillée dans le journal du serveur, jamais dans la réponse.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, String>> autreErreur(Exception e) {
        if (e instanceof ErrorResponse prevueParSpring) {
            HttpStatus statut = HttpStatus.valueOf(prevueParSpring.getStatusCode().value());
            return reponse(statut, statut.getReasonPhrase());
        }
        log.error("Erreur imprévue", e);
        return reponse(HttpStatus.INTERNAL_SERVER_ERROR,
                "Erreur interne : réessayer, puis prévenir l'administrateur si elle persiste");
    }

    private static ResponseEntity<Map<String, String>> reponse(HttpStatus statut, String message) {
        return ResponseEntity.status(statut).body(Map.of("message", message));
    }
}
