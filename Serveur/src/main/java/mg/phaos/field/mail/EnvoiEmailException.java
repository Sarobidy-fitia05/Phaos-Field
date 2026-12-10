package mg.phaos.field.mail;

/** L'email n'a pas pu être remis au serveur SMTP. */
public class EnvoiEmailException extends RuntimeException {
    public EnvoiEmailException(String message, Throwable cause) {
        super(message, cause);
    }
}