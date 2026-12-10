package mg.phaos.field.mail;

/** Texte de l'email « Vos identifiants de connexion ». */
public final class ModeleEmailIdentifiants {

    static final String OBJET = "Vos identifiants de connexion – PHAOS FIELD";

    private static final String CORPS = """
            Bonjour %1$s,

            Votre compte utilisateur sur la plateforme PHAOS FIELD a été créé avec succès par l'administrateur.

            Voici vos informations de connexion :

            - Nom et prénom : %1$s
            - Adresse email : %2$s
            - Mot de passe temporaire : %3$s

            Vous pouvez maintenant vous connecter à la plateforme PHAOS FIELD avec ces identifiants.
            Pour des raisons de sécurité, nous vous recommandons de modifier votre mot de passe dès votre première connexion.

            Cordialement,
            L'équipe PHAOS FIELD.
            """;

    private ModeleEmailIdentifiants() {}

    public static MessageEmail construire(String nomComplet, String email, String motDePasseTemporaire) {
        return new MessageEmail(email, OBJET, CORPS.formatted(nomComplet, email, motDePasseTemporaire));
    }
}