package mg.phaos.field.commun;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Recherche d'un utilisateur actif, partagée par toutes les actions qui ont un auteur
 * (corrections, décisions, exports, administration des comptes).
 */
@Component
public class Utilisateurs {

    private final JdbcTemplate jdbc;

    public Utilisateurs(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Identifiant d'un utilisateur actif, retrouvé par son email ou son compte Kobo.
     * @throws ErreurMetier 400 si l'utilisateur n'existe pas ou est désactivé
     */
    public UUID idActif(String emailOuCompteKobo) {
        String cle = ErreurMetier.exigerTexte(emailOuCompteKobo, "auteur");
        List<UUID> ids = jdbc.queryForList("""
                SELECT id_utilisateur FROM phaos.utilisateur
                WHERE (lower(email) = lower(?) OR nom_utilisateur_kobo = ?) AND statut = 'actif'""",
                UUID.class, cle, cle);
        if (ids.isEmpty()) {
            throw ErreurMetier.demandeInvalide("Utilisateur inconnu ou désactivé : " + cle);
        }
        return ids.get(0);
    }

    /** Vrai si l'utilisateur a un identifiant KoboCollect (obligatoire pour un enquêteur). */
    public boolean aUnCompteKobo(UUID idUtilisateur) {
        Boolean oui = jdbc.queryForObject(
                "SELECT nom_utilisateur_kobo IS NOT NULL FROM phaos.utilisateur WHERE id_utilisateur = ?",
                Boolean.class, idUtilisateur);
        return Boolean.TRUE.equals(oui);
    }
}
