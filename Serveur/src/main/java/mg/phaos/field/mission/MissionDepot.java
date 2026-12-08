package mg.phaos.field.mission;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Accès à la base pour le référentiel du terrain (process P4) : projets, missions, sites, équipes, affectations.
 * Uniquement du SQL : les règles sont dans {@link MissionService}.
 * Aucune suppression (l'utilisateur de base phaos_app n'a pas ce droit) : on clôture, on désactive.
 */
@Repository
public class MissionDepot {

    private final JdbcTemplate jdbc;

    public MissionDepot(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record MissionLue(UUID id, String code, String statut, UUID idProjet) {}

    public record EquipeLue(UUID id, String code, UUID idMission) {}

    public record ProjetAEnregistrer(String code, String nom, String client, String typeProjet,
                                     LocalDate dateDebut, LocalDate dateFin) {}

    public record MissionAEnregistrer(UUID idProjet, String code, String nom, String typeMission, String zone,
                                      String objectif, LocalDate dateDebutPrevue, LocalDate dateFinPrevue) {}

    public record SiteAEnregistrer(UUID idProjet, String code, String nom, String typeSite, String localite,
                                   String region, BigDecimal latitude, BigDecimal longitude) {}

    // ------------------------------------------------------------------ lecture

    public List<Map<String, Object>> projets() {
        return jdbc.queryForList("""
                SELECT p.id_projet AS id, p.code_projet AS code, p.nom, p.client, p.type_projet, p.date_debut, p.date_fin,
                       p.statut, (SELECT count(*) FROM phaos.mission m WHERE m.id_projet = p.id_projet) AS missions
                FROM phaos.projet p ORDER BY p.code_projet DESC""");
    }

    public List<Map<String, Object>> missions() {
        return jdbc.queryForList("""
                SELECT m.id_mission AS id, m.code_mission AS code, m.nom, m.type_mission, m.zone, m.statut,
                       m.date_debut_prevue, m.date_fin_prevue, p.code_projet AS projet,
                       (SELECT count(*) FROM phaos.couvrir c WHERE c.id_mission = m.id_mission) AS sites,
                       (SELECT count(*) FROM phaos.equipe e WHERE e.id_mission = m.id_mission) AS equipes,
                       (SELECT count(DISTINCT pa.id_utilisateur) FROM phaos.participer pa JOIN phaos.role r ON r.id_role = pa.id_role
                         WHERE pa.id_mission = m.id_mission AND r.code_role = 'ENQUETEUR') AS enqueteurs,
                       (SELECT count(*) FROM phaos.soumission s WHERE s.id_mission = m.id_mission) AS soumissions,
                       (SELECT count(*) FROM phaos.soumission s WHERE s.id_mission = m.id_mission AND s.statut = 'valide') AS validees,
                       (SELECT string_agg(DISTINCT f.code_formulaire, ', ') FROM phaos.affecter a
                          JOIN phaos.version_formulaire v ON v.id_version = a.id_version
                          JOIN phaos.formulaire f ON f.id_formulaire = v.id_formulaire
                         WHERE a.id_mission = m.id_mission AND a.active) AS formulaires
                FROM phaos.mission m JOIN phaos.projet p ON p.id_projet = m.id_projet
                ORDER BY m.code_mission DESC""");
    }

    public Optional<Map<String, Object>> mission(UUID id) {
        return jdbc.queryForList("""
                SELECT m.id_mission AS id, m.code_mission AS code, m.nom, m.objectif, m.type_mission, m.zone, m.statut,
                       m.date_debut_prevue, m.date_fin_prevue, p.code_projet AS projet, p.nom AS projet_nom
                FROM phaos.mission m JOIN phaos.projet p ON p.id_projet = m.id_projet
                WHERE m.id_mission = ?""", id).stream().findFirst();
    }

    public List<Map<String, Object>> sitesDeLaMission(UUID idMission) {
        return jdbc.queryForList("""
                SELECT s.id_site AS id, s.code_site AS code, s.nom, s.type_site, s.localite, s.region,
                       s.latitude, s.longitude,
                       (SELECT count(*) FROM phaos.soumission so WHERE so.id_site = s.id_site AND so.id_mission = ?) AS soumissions
                FROM phaos.couvrir c JOIN phaos.site s ON s.id_site = c.id_site
                WHERE c.id_mission = ? ORDER BY s.code_site""", idMission, idMission);
    }

    public List<Map<String, Object>> equipesDeLaMission(UUID idMission) {
        return jdbc.queryForList("""
                SELECT e.id_equipe AS id, e.code_equipe AS code, e.nom,
                       coalesce(json_agg(json_build_object('nom', coalesce(u.prenom || ' ' || u.nom, u.nom),
                                'email', u.email, 'compte_kobo', u.nom_utilisateur_kobo, 'statut', u.statut)
                                ORDER BY u.nom) FILTER (WHERE u.id_utilisateur IS NOT NULL), '[]')::text AS membres
                FROM phaos.equipe e
                LEFT JOIN phaos.appartenir ap ON ap.id_equipe = e.id_equipe
                LEFT JOIN phaos.utilisateur u ON u.id_utilisateur = ap.id_utilisateur
                WHERE e.id_mission = ? GROUP BY e.id_equipe ORDER BY e.code_equipe""", idMission);
    }

    public List<Map<String, Object>> participants(UUID idMission) {
        return jdbc.queryForList("""
                SELECT coalesce(u.prenom || ' ' || u.nom, u.nom) AS nom, u.email, u.nom_utilisateur_kobo AS compte_kobo,
                       r.code_role AS role, u.statut, p.date_affectation
                FROM phaos.participer p JOIN phaos.utilisateur u ON u.id_utilisateur = p.id_utilisateur
                JOIN phaos.role r ON r.id_role = p.id_role
                WHERE p.id_mission = ? ORDER BY r.code_role, u.nom""", idMission);
    }

    public List<Map<String, Object>> formulairesAffectes(UUID idMission) {
        return jdbc.queryForList("""
                SELECT f.code_formulaire AS code, f.titre, f.uid_asset_kobo AS uid, v.numero_version AS version,
                       a.date_affectation, a.active
                FROM phaos.affecter a JOIN phaos.version_formulaire v ON v.id_version = a.id_version
                JOIN phaos.formulaire f ON f.id_formulaire = v.id_formulaire
                WHERE a.id_mission = ? ORDER BY a.active DESC, a.date_affectation DESC""", idMission);
    }

    public List<Map<String, Object>> avancement(UUID idMission) {
        return jdbc.queryForList("""
                SELECT statut, count(*) AS nombre FROM phaos.soumission WHERE id_mission = ?
                GROUP BY statut ORDER BY statut""", idMission);
    }

    public List<Map<String, Object>> sites(String codeProjet) {
        return jdbc.queryForList("""
                SELECT s.id_site AS id, s.code_site AS code, s.nom, s.localite, s.region, s.latitude, s.longitude,
                       p.code_projet AS projet
                FROM phaos.site s JOIN phaos.projet p ON p.id_projet = s.id_projet
                WHERE (?::text IS NULL OR p.code_projet = ?) ORDER BY s.code_site""", codeProjet, codeProjet);
    }

    /** Personnes actives pouvant rejoindre une équipe (les enquêteurs doivent avoir un compte Kobo). */
    public List<Map<String, Object>> candidats() {
        return jdbc.queryForList("""
                SELECT coalesce(u.prenom || ' ' || u.nom, u.nom) AS nom, u.email, u.nom_utilisateur_kobo AS compte_kobo,
                       r.code_role AS role
                FROM phaos.utilisateur u LEFT JOIN phaos.role r ON r.id_role = u.id_role_global
                WHERE u.statut = 'actif' ORDER BY u.nom""");
    }

    public Optional<MissionLue> verrouillerMission(UUID id) {
        return jdbc.query("""
                SELECT id_mission, code_mission, statut, id_projet FROM phaos.mission WHERE id_mission = ? FOR UPDATE""",
                (rs, i) -> new MissionLue(rs.getObject("id_mission", UUID.class), rs.getString("code_mission"),
                        rs.getString("statut"), rs.getObject("id_projet", UUID.class)), id).stream().findFirst();
    }

    public Optional<EquipeLue> equipe(UUID id) {
        return jdbc.query("SELECT id_equipe, code_equipe, id_mission FROM phaos.equipe WHERE id_equipe = ?",
                (rs, i) -> new EquipeLue(rs.getObject("id_equipe", UUID.class), rs.getString("code_equipe"),
                        rs.getObject("id_mission", UUID.class)), id).stream().findFirst();
    }

    public Optional<UUID> idProjet(String codeProjet) {
        return jdbc.queryForList("SELECT id_projet FROM phaos.projet WHERE code_projet = ?", UUID.class, codeProjet)
                .stream().findFirst();
    }

    public Optional<UUID> idSiteDuProjet(String codeSite, UUID idProjet) {
        return jdbc.queryForList("SELECT id_site FROM phaos.site WHERE code_site = ? AND id_projet = ?",
                UUID.class, codeSite, idProjet).stream().findFirst();
    }

    /** Numéro suivant pour un code « PREFIXE-AAAA-NNN » (projet ou mission). */
    public int prochainNumero(String table, String colonne, String prefixeAnnee) {
        Integer max = jdbc.queryForObject("SELECT coalesce(max(substring(" + colonne + " from '\\d{3}$')::int), 0) FROM phaos."
                + table + " WHERE " + colonne + " LIKE ?", Integer.class, prefixeAnnee + "%");
        return (max == null ? 0 : max) + 1;
    }

    public int prochainNumeroEquipe(UUID idMission) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM phaos.equipe WHERE id_mission = ?", Integer.class, idMission);
        return (n == null ? 0 : n) + 1;
    }

    /** Ce qui manque pour démarrer la mission (sites, enquêteurs actifs, formulaire affecté). */
    public Map<String, Object> preparation(UUID idMission) {
        return jdbc.queryForMap("""
                SELECT (SELECT count(*) FROM phaos.couvrir WHERE id_mission = ?) AS sites,
                       (SELECT count(*) FROM phaos.participer p JOIN phaos.role r ON r.id_role = p.id_role
                          JOIN phaos.utilisateur u ON u.id_utilisateur = p.id_utilisateur
                         WHERE p.id_mission = ? AND r.code_role = 'ENQUETEUR' AND u.statut = 'actif') AS enqueteurs,
                       (SELECT count(*) FROM phaos.affecter WHERE id_mission = ? AND active) AS formulaires""",
                idMission, idMission, idMission);
    }

    public int soumissionsATraiter(UUID idMission) {
        Integer n = jdbc.queryForObject("""
                SELECT count(*) FROM phaos.soumission WHERE id_mission = ? AND statut IN ('collecte', 'a_verifier', 'corrige')""",
                Integer.class, idMission);
        return n == null ? 0 : n;
    }

    // ------------------------------------------------------------------ écriture

    public UUID enregistrerProjet(ProjetAEnregistrer p) {
        return jdbc.queryForObject("""
                INSERT INTO phaos.projet (code_projet, nom, client, type_projet, date_debut, date_fin)
                VALUES (?, ?, ?, ?, ?, ?) RETURNING id_projet""", UUID.class,
                p.code(), p.nom(), p.client(), p.typeProjet(), p.dateDebut(), p.dateFin());
    }

    public UUID enregistrerMission(MissionAEnregistrer m) {
        return jdbc.queryForObject("""
                INSERT INTO phaos.mission (code_mission, nom, type_mission, zone, objectif, date_debut_prevue,
                                           date_fin_prevue, statut, id_projet)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'planifiee', ?) RETURNING id_mission""", UUID.class,
                m.code(), m.nom(), m.typeMission(), m.zone(), m.objectif(), m.dateDebutPrevue(), m.dateFinPrevue(), m.idProjet());
    }

    public void modifierMission(UUID id, MissionAEnregistrer m) {
        jdbc.update("""
                UPDATE phaos.mission SET nom = ?, type_mission = ?, zone = ?, objectif = ?,
                       date_debut_prevue = ?, date_fin_prevue = ? WHERE id_mission = ?""",
                m.nom(), m.typeMission(), m.zone(), m.objectif(), m.dateDebutPrevue(), m.dateFinPrevue(), id);
    }

    public void changerStatutMission(UUID id, String statut) {
        jdbc.update("UPDATE phaos.mission SET statut = ? WHERE id_mission = ?", statut, id);
    }

    public void desactiverAffectations(UUID idMission) {
        jdbc.update("UPDATE phaos.affecter SET active = false WHERE id_mission = ?", idMission);
    }

    public UUID enregistrerSite(SiteAEnregistrer s) {
        return jdbc.queryForObject("""
                INSERT INTO phaos.site (code_site, nom, type_site, localite, region, latitude, longitude, id_projet)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING id_site""", UUID.class,
                s.code(), s.nom(), s.typeSite(), s.localite(), s.region(), s.latitude(), s.longitude(), s.idProjet());
    }

    public void rattacherSite(UUID idMission, UUID idSite) {
        jdbc.update("INSERT INTO phaos.couvrir (id_mission, id_site) VALUES (?, ?) ON CONFLICT DO NOTHING", idMission, idSite);
    }

    public UUID enregistrerEquipe(UUID idMission, String code, String nom) {
        return jdbc.queryForObject("""
                INSERT INTO phaos.equipe (code_equipe, nom, id_mission) VALUES (?, ?, ?) RETURNING id_equipe""",
                UUID.class, code, nom, idMission);
    }

    public void ajouterMembre(UUID idEquipe, UUID idMission, UUID idUtilisateur, String codeRole) {
        jdbc.update("INSERT INTO phaos.appartenir (id_utilisateur, id_equipe) VALUES (?, ?) ON CONFLICT DO NOTHING",
                idUtilisateur, idEquipe);
        jdbc.update("""
                INSERT INTO phaos.participer (id_utilisateur, id_mission, id_role)
                SELECT ?, ?, id_role FROM phaos.role WHERE code_role = ? ON CONFLICT DO NOTHING""",
                idUtilisateur, idMission, codeRole);
    }

    public void affecterVersion(UUID idMission, UUID idVersion) {
        jdbc.update("""
                INSERT INTO phaos.affecter (id_mission, id_version, active) VALUES (?, ?, true)
                ON CONFLICT (id_mission, id_version) DO UPDATE SET active = true, date_affectation = current_date""",
                idMission, idVersion);
    }
}
