package mg.phaos.field.mail;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ModeleEmailIdentifiantsTest {

    @Test
    void emailContientObjetDestinataireEtIdentifiants() {
        MessageEmail m = ModeleEmailIdentifiantsTest.modele();

        assertThat(m.destinataire()).isEqualTo("rakoto@phaos.mg");
        assertThat(m.objet()).isEqualTo("Vos identifiants de connexion – PHAOS FIELD");
        assertThat(m.corps())
                .contains("Bonjour Rakoto Jean,")
                .contains("- Adresse email : rakoto@phaos.mg")
                .contains("- Mot de passe temporaire : Abc234xyz789QR");
    }

    private static MessageEmail modele() {
        return ModeleEmailIdentifiants.construire("Rakoto Jean", "rakoto@phaos.mg", "Abc234xyz789QR");
    }
}