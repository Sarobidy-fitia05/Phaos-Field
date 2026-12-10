package mg.phaos.field.commun;

import org.springframework.http.HttpStatus;

/**
 * La seule exception métier de PHAOS FIELD : un refus expliqué à l'utilisateur.
 * Le code HTTP et le message sont renvoyés tels quels par {@link GestionnaireErreurs}.
 * Immuable : on la crée par une des fabriques nommées, qui disent la nature du refus.
 */
public final class ErreurMetier extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final HttpStatus statut;

    private ErreurMetier(HttpStatus statut, String message) {
        super(message);
        this.statut = statut;
    }

    /** 400 : la demande est incomplète ou invalide (champ manquant, valeur inconnue). */
    public static ErreurMetier demandeInvalide(String message) {
        return new ErreurMetier(HttpStatus.BAD_REQUEST, message);
    }

    /** 404 : l'élément demandé n'existe pas. */
    public static ErreurMetier introuvable(String message) {
        return new ErreurMetier(HttpStatus.NOT_FOUND, message);
    }

    /** 409 : l'action est impossible dans l'état actuel (soumission verrouillée, anomalie ouverte…). */
    public static ErreurMetier conflit(String message) {
        return new ErreurMetier(HttpStatus.CONFLICT, message);
    }

    /** 502 : un service externe dont dépend l'action (serveur d'email, Kobo…) n'a pas répondu correctement. */
    public static ErreurMetier serviceExterneIndisponible(String message) {
        return new ErreurMetier(HttpStatus.BAD_GATEWAY, message);
    }

    /** Vérifie qu'un champ texte est renseigné, et le renvoie sans espaces autour. */
    public static String exigerTexte(String valeur, String nomDuChamp) {
        if (valeur == null || valeur.isBlank()) {
            throw demandeInvalide("Le champ « " + nomDuChamp + " » est obligatoire");
        }
        return valeur.trim();
    }

    public HttpStatus statut() {
        return statut;
    }
}