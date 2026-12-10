package mg.phaos.field.mail;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

class EmailServiceTest {

    private final JavaMailSender smtp = mock(JavaMailSender.class);
    private final EmailService service = new EmailService(smtp, "no-reply@phaos.mg");
    private final MessageEmail message = new MessageEmail("a@phaos.mg", "Objet", "Corps");

    @Test
    void transmetLeMessageAuServeurSmtp() {
        service.envoyer(message);
        verify(smtp).send(any(SimpleMailMessage.class));
    }

    @Test
    void traduitUneErreurSmtpEnEnvoiEmailException() {
        doThrow(new MailSendException("SMTP indisponible")).when(smtp).send(any(SimpleMailMessage.class));
        assertThatThrownBy(() -> service.envoyer(message)).isInstanceOf(EnvoiEmailException.class);
    }
}
