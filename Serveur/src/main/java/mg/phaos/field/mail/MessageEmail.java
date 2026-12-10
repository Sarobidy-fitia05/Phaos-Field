package mg.phaos.field.mail;

/** Un email prêt à partir. Immuable. */
public record MessageEmail(String destinataire, String objet, String corps) {

}