package mg.phaos.field.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

/** Envoi d'emails texte. Le contenu du message n'est jamais journalisé (il peut contenir un secret). */
@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);

    private final JavaMailSender expediteur;
    private final String adresseExpediteur;

    public EmailService(JavaMailSender expediteur, @Value("${phaos.mail.expediteur}") String adresseExpediteur) {
        this.expediteur = expediteur;
        this.adresseExpediteur = adresseExpediteur;
    }

    public void envoyer(MessageEmail message) {
        try {
            expediteur.send(versMessageSimple(message));
        } catch (MailException e) {
            log.error("Envoi d'email impossible vers {} : {}", message.destinataire(), e.getMessage());
            throw new EnvoiEmailException("Envoi de l'email impossible", e);
        }
    }

    private SimpleMailMessage versMessageSimple(MessageEmail message) {
        SimpleMailMessage mail = new SimpleMailMessage();
        mail.setFrom(adresseExpediteur);
        mail.setTo(message.destinataire());
        mail.setSubject(message.objet());
        mail.setText(message.corps());
        return mail;
    }
}