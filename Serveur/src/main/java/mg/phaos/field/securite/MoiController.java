package mg.phaos.field.securite;

import java.util.List;
import java.util.Map;
import mg.phaos.field.commun.ErreurMetier;
import mg.phaos.field.commun.JournalAudit;
import mg.phaos.field.commun.JournalAudit.Evenement;
import mg.phaos.field.commun.Utilisateurs;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET  /api/moi                 l'utilisateur connecté (nom, rôles, mot de passe à changer ?)
 * POST /api/moi/mot-de-passe    {"actuel","nouveau"} : chacun change lui-même son mot de passe
 */
@RestController
public class MoiController {

    private static final int LONGUEUR_MINIMALE = 10;

    private final JdbcTemplate jdbc;
    private final PasswordEncoder encodeur;
    private final JournalAudit journal;
    private final Utilisateurs utilisateurs;

    public MoiController(JdbcTemplate jdbc, PasswordEncoder encodeur, JournalAudit journal, Utilisateurs utilisateurs) {
        this.jdbc = jdbc;
        this.encodeur = encodeur;
        this.journal = journal;
        this.utilisateurs = utilisateurs;
    }

    public record Moi(String email, String nom, boolean doitChangerMotDePasse, List<String> roles) {}

    public record CorpsMotDePasse(String actuel, String nouveau) {}

    public record Message(String message) {}

    @GetMapping("/api/moi")
    public Moi moi(Authentication auth) {
        Map<String, Object> u = jdbc.queryForMap(
                "SELECT nom, prenom, doit_changer_mdp FROM phaos.utilisateur WHERE lower(email) = lower(?)", auth.getName());
        Object prenom = u.get("prenom");
        String nom = (prenom == null ? "" : prenom + " ") + u.get("nom");
        return new Moi(auth.getName(), nom, Boolean.TRUE.equals(u.get("doit_changer_mdp")), roles(auth));
    }

    @PostMapping("/api/moi/mot-de-passe")
    public Message changerMotDePasse(@RequestBody CorpsMotDePasse corps, Authentication auth) {
        String actuel = ErreurMetier.exigerTexte(corps.actuel(), "actuel");
        String nouveau = exigerNouveauValable(corps.nouveau(), actuel);
        exigerMotDePasseActuel(auth.getName(), actuel);
        jdbc.update("""
                UPDATE phaos.utilisateur SET mot_de_passe_hash = ?, doit_changer_mdp = false
                WHERE lower(email) = lower(?)""", encodeur.encode(nouveau), auth.getName());
        journal.enregistrer(Evenement.reussite("MOT_DE_PASSE_CHANGE", "utilisateur", null, Map.of(),
                utilisateurs.idActif(auth.getName())));
        return new Message("Mot de passe changé");
    }

    private static String exigerNouveauValable(String nouveau, String actuel) {
        if (nouveau == null || nouveau.length() < LONGUEUR_MINIMALE) {
            throw ErreurMetier.demandeInvalide(
                    "Le nouveau mot de passe doit faire au moins " + LONGUEUR_MINIMALE + " caractères");
        }
        if (nouveau.equals(actuel)) {
            throw ErreurMetier.demandeInvalide("Le nouveau mot de passe doit être différent de l'actuel");
        }
        return nouveau;
    }

    private void exigerMotDePasseActuel(String email, String actuel) {
        String hash = jdbc.queryForObject(
                "SELECT mot_de_passe_hash FROM phaos.utilisateur WHERE lower(email) = lower(?)", String.class, email);
        if (hash == null || !encodeur.matches(actuel, hash)) {
            throw ErreurMetier.demandeInvalide("Mot de passe actuel incorrect");
        }
    }

    private static List<String> roles(Authentication auth) {
        return auth.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .map(a -> a.replaceFirst("^ROLE_", "")).sorted().toList();
    }
}
