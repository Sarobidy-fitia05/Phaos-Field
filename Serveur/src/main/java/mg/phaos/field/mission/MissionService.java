package mg.phaos.field.mission;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Year;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import mg.phaos.field.commun.ErreurMetier;
import mg.phaos.field.commun.JournalAudit;
import mg.phaos.field.commun.JournalAudit.Evenement;
import mg.phaos.field.commun.Utilisateurs;
import mg.phaos.field.formulaire.FormulaireService;
import mg.phaos.field.mission.MissionDepot.EquipeLue;
import mg.phaos.field.mission.MissionDepot.MissionAEnregistrer;
import mg.phaos.field.mission.MissionDepot.MissionLue;
import mg.phaos.field.mission.MissionDepot.ProjetAEnregistrer;
import mg.phaos.field.mission.MissionDepot.SiteAEnregistrer;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Process P4 « Préparer la mission » (flowchart FC7) : règles du référentiel terrain.
 * Cycle de vie d'une mission : planifiée → en cours → clôturée.
 * <ul>
 *   <li>Démarrer exige au moins un site, un enquêteur actif et un formulaire affecté.</li>
 *   <li>Clôturer exige qu'il ne reste aucune soumission à traiter ; les affectations de formulaire sont alors désactivées.</li>
 *   <li>Une mission clôturée n'est plus modifiable.</li>
 * </ul>
 */
@Service
public class MissionService {

    private static final Set<String> ROLES_D_EQUIPE = Set.of("ENQUETEUR", "SUPERVISEUR", "CHEF_MISSION");

    private final MissionDepot depot;
    private final TransactionTemplate transaction;
    private final FormulaireService formulaires;
    private final JournalAudit journal;
    private final Utilisateurs utilisateurs;
    private final ObjectMapper json;

    public MissionService(MissionDepot depot, TransactionTemplate transaction, FormulaireService formulaires,
                          JournalAudit journal, Utilisateurs utilisateurs, ObjectMapper json) {
        this.depot = depot;
        this.transaction = transaction;
        this.formulaires = formulaires;
        this.journal = journal;
        this.utilisateurs = utilisateurs;
        this.json = json;
    }

    // ------------------------------------------------------------------ demandes et résultats (immuables)

    public record NouveauProjet(String nom, String client, String typeProjet, LocalDate dateDebut, LocalDate dateFin) {}

    public record DonneesMission(String codeProjet, String nom, String typeMission, String zone, String objectif,
                                 LocalDate dateDebutPrevue, LocalDate dateFinPrevue) {}

    public record NouveauSite(String codeProjet, String code, String nom, String typeSite, String localite,
                              String region, BigDecimal latitude, BigDecimal longitude) {}

    public record NouveauMembre(String email, String role) {}

    public record Reference(UUID id, String code) {}

    public record StatutMission(UUID id, String code, String statut) {}

    // ------------------------------------------------------------------ lecture

    public List<Map<String, Object>> projets() {
        return depot.projets();
    }

    public List<Map<String, Object>> missions() {
        return depot.missions();
    }

    public List<Map<String, Object>> sites(String codeProjet) {
        return depot.sites(codeProjet == null || codeProjet.isBlank() ? null : codeProjet.trim());
    }

    public List<Map<String, Object>> candidats() {
        return depot.candidats();
    }

    /** Dossier complet d'une mission : fiche, sites, équipes, participants, formulaires, avancement. */
    public Map<String, Object> dossier(UUID idMission) {
        Map<String, Object> dossier = new LinkedHashMap<>();
        dossier.put("mission", depot.mission(idMission)
                .orElseThrow(() -> ErreurMetier.introuvable("Mission introuvable : " + idMission)));
        dossier.put("sites", depot.sitesDeLaMission(idMission));
        dossier.put("equipes", equipesAvecMembres(idMission));
        dossier.put("participants", depot.participants(idMission));
        dossier.put("formulaires", depot.formulairesAffectes(idMission));
        dossier.put("avancement", depot.avancement(idMission));
        dossier.put("preparation", depot.preparation(idMission));
        return dossier;
    }

    private List<Map<String, Object>> equipesAvecMembres(UUID idMission) {
        List<Map<String, Object>> equipes = new ArrayList<>();
        for (Map<String, Object> e : depot.equipesDeLaMission(idMission)) {
            Map<String, Object> copie = new LinkedHashMap<>(e);
            copie.put("membres", lireMembres((String) e.get("membres")));
            equipes.add(copie);
        }
        return equipes;
    }

    private Object lireMembres(String membresJson) {
        try {
            return json.readTree(membresJson);
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }

    // ------------------------------------------------------------------ projet

    public Reference creerProjet(NouveauProjet demande, String auteur) {
        String nom = ErreurMetier.exigerTexte(demande.nom(), "nom");
        exigerDatesOrdonnees(demande.dateDebut(), demande.dateFin());
        return transaction.execute(t -> {
            UUID idAuteur = utilisateurs.idActif(auteur);
            int annee = anneeDe(demande.dateDebut());
            String code = CodesReferentiel.codeProjet(annee, depot.prochainNumero("projet", "code_projet", "PRJ-" + annee + "-"));
            UUID id = depot.enregistrerProjet(new ProjetAEnregistrer(code, nom, texteOuNull(demande.client()),
                    texteOuNull(demande.typeProjet()), demande.dateDebut(), demande.dateFin()));
            journal.enregistrer(Evenement.reussite("PROJET_CREE", "projet", id, Map.of("code", code), idAuteur));
            return new Reference(id, code);
        });
    }

    // ------------------------------------------------------------------ mission

    public Reference creerMission(DonneesMission demande, String auteur) {
        MissionAEnregistrer sansCode = missionValidee(demande, null);
        return transaction.execute(t -> {
            UUID idAuteur = utilisateurs.idActif(auteur);
            int annee = anneeDe(demande.dateDebutPrevue());
            String code = CodesReferentiel.codeMission(annee,
                    depot.prochainNumero("mission", "code_mission", "MIS-" + annee + "-"));
            UUID id = depot.enregistrerMission(new MissionAEnregistrer(sansCode.idProjet(), code, sansCode.nom(),
                    sansCode.typeMission(), sansCode.zone(), sansCode.objectif(),
                    sansCode.dateDebutPrevue(), sansCode.dateFinPrevue()));
            journal.enregistrer(Evenement.reussite("MISSION_CREEE", "mission", id, Map.of("code", code), idAuteur));
            return new Reference(id, code);
        });
    }

    public Reference modifierMission(UUID idMission, DonneesMission demande, String auteur) {
        return transaction.execute(t -> {
            UUID idAuteur = utilisateurs.idActif(auteur);
            MissionLue mission = missionModifiable(idMission);
            depot.modifierMission(idMission, missionValidee(demande, mission.idProjet()));
            journal.enregistrer(Evenement.reussite("MISSION_MODIFIEE", "mission", idMission,
                    Map.of("code", mission.code()), idAuteur));
            return new Reference(idMission, mission.code());
        });
    }

    /** Planifiée → en cours, si la mission est prête (FC7 : au moins un site, un enquêteur, un formulaire). */
    public StatutMission demarrer(UUID idMission, String auteur) {
        return transaction.execute(t -> {
            UUID idAuteur = utilisateurs.idActif(auteur);
            MissionLue mission = missionAuStatut(idMission, "planifiee", "démarrée");
            exigerMissionPrete(idMission);
            return changerStatut(mission, "en_cours", "MISSION_DEMARREE", idAuteur);
        });
    }

    /** En cours → clôturée, s'il ne reste aucune soumission à traiter. */
    public StatutMission cloturer(UUID idMission, String auteur) {
        return transaction.execute(t -> {
            UUID idAuteur = utilisateurs.idActif(auteur);
            MissionLue mission = missionAuStatut(idMission, "en_cours", "clôturée");
            int aTraiter = depot.soumissionsATraiter(idMission);
            if (aTraiter > 0) {
                throw ErreurMetier.conflit("Clôture impossible : " + aTraiter
                        + " soumission(s) encore à traiter (collectée, à vérifier ou corrigée)");
            }
            depot.desactiverAffectations(idMission);
            return changerStatut(mission, "cloturee", "MISSION_CLOTUREE", idAuteur);
        });
    }

    private void exigerMissionPrete(UUID idMission) {
        Map<String, Object> p = depot.preparation(idMission);
        List<String> manques = new ArrayList<>();
        if (nombre(p.get("sites")) == 0) {
            manques.add("au moins un site");
        }
        if (nombre(p.get("enqueteurs")) == 0) {
            manques.add("au moins un enquêteur actif dans une équipe");
        }
        if (nombre(p.get("formulaires")) == 0) {
            manques.add("un formulaire affecté");
        }
        if (!manques.isEmpty()) {
            throw ErreurMetier.conflit("Mission pas encore prête, il manque : " + String.join(", ", manques));
        }
    }

    private StatutMission changerStatut(MissionLue mission, String nouveau, String actionAudit, UUID idAuteur) {
        depot.changerStatutMission(mission.id(), nouveau);
        journal.enregistrer(Evenement.reussite(actionAudit, "mission", mission.id(),
                Map.of("code", mission.code(), "ancien", mission.statut(), "nouveau", nouveau), idAuteur));
        return new StatutMission(mission.id(), mission.code(), nouveau);
    }

    // ------------------------------------------------------------------ sites

    public Reference creerSite(NouveauSite demande, String auteur) {
        String code = ErreurMetier.exigerTexte(demande.code(), "code").toUpperCase();
        if (!CodesReferentiel.codeSiteValide(code)) {
            throw ErreurMetier.demandeInvalide("Code de site invalide : " + code + " (format attendu : TNR-001)");
        }
        exigerCoordonnees(demande.latitude(), demande.longitude());
        return transaction.execute(t -> {
            UUID idAuteur = utilisateurs.idActif(auteur);
            UUID idProjet = projet(demande.codeProjet());
            UUID id = enregistrerSite(new SiteAEnregistrer(idProjet, code, ErreurMetier.exigerTexte(demande.nom(), "nom"),
                    texteOuNull(demande.typeSite()), texteOuNull(demande.localite()), texteOuNull(demande.region()),
                    demande.latitude(), demande.longitude()));
            journal.enregistrer(Evenement.reussite("SITE_CREE", "site", id, Map.of("code", code), idAuteur));
            return new Reference(id, code);
        });
    }

    public Reference rattacherSite(UUID idMission, String codeSite, String auteur) {
        String code = ErreurMetier.exigerTexte(codeSite, "codeSite").toUpperCase();
        return transaction.execute(t -> {
            UUID idAuteur = utilisateurs.idActif(auteur);
            MissionLue mission = missionModifiable(idMission);
            UUID idSite = depot.idSiteDuProjet(code, mission.idProjet()).orElseThrow(() ->
                    ErreurMetier.introuvable("Site " + code + " introuvable dans le projet de la mission"));
            depot.rattacherSite(idMission, idSite);
            journal.enregistrer(Evenement.reussite("SITE_RATTACHE", "mission", idMission,
                    Map.of("mission", mission.code(), "site", code), idAuteur));
            return new Reference(idSite, code);
        });
    }

    private UUID enregistrerSite(SiteAEnregistrer site) {
        try {
            return depot.enregistrerSite(site);
        } catch (DuplicateKeyException e) {
            throw ErreurMetier.conflit("Le code de site " + site.code() + " existe déjà");
        }
    }

    // ------------------------------------------------------------------ équipes

    public Reference creerEquipe(UUID idMission, String nom, String auteur) {
        return transaction.execute(t -> {
            UUID idAuteur = utilisateurs.idActif(auteur);
            MissionLue mission = missionModifiable(idMission);
            String code = CodesReferentiel.codeEquipe(depot.prochainNumeroEquipe(idMission));
            String nomEquipe = nom == null || nom.isBlank() ? "Équipe " + code : nom.trim();
            UUID id = depot.enregistrerEquipe(idMission, code, nomEquipe);
            journal.enregistrer(Evenement.reussite("EQUIPE_CREEE", "mission", idMission,
                    Map.of("mission", mission.code(), "equipe", code), idAuteur));
            return new Reference(id, code);
        });
    }

    /** Ajoute une personne à une équipe ; elle participe alors à la mission avec ce rôle. */
    public Reference ajouterMembre(UUID idEquipe, NouveauMembre demande, String auteur) {
        String role = roleDEquipe(demande.role());
        return transaction.execute(t -> {
            UUID idAuteur = utilisateurs.idActif(auteur);
            EquipeLue equipe = depot.equipe(idEquipe)
                    .orElseThrow(() -> ErreurMetier.introuvable("Équipe introuvable : " + idEquipe));
            MissionLue mission = missionModifiable(equipe.idMission());
            UUID idMembre = utilisateurs.idActif(demande.email());
            if ("ENQUETEUR".equals(role) && !utilisateurs.aUnCompteKobo(idMembre)) {
                throw ErreurMetier.demandeInvalide("Cet enquêteur n'a pas d'identifiant KoboCollect : "
                        + "le renseigner d'abord dans Utilisateurs");
            }
            depot.ajouterMembre(idEquipe, mission.id(), idMembre, role);
            journal.enregistrer(Evenement.reussite("MEMBRE_AJOUTE", "mission", mission.id(),
                    Map.of("equipe", equipe.code(), "membre", demande.email(), "role", role), idAuteur));
            return new Reference(idEquipe, equipe.code());
        });
    }

    // ------------------------------------------------------------------ formulaire

    public Reference affecterFormulaire(UUID idMission, String codeFormulaire, String auteur) {
        String code = ErreurMetier.exigerTexte(codeFormulaire, "codeFormulaire");
        return transaction.execute(t -> {
            UUID idAuteur = utilisateurs.idActif(auteur);
            MissionLue mission = missionModifiable(idMission);
            UUID idVersion = formulaires.versionAAffecter(code);
            depot.affecterVersion(idMission, idVersion);
            journal.enregistrer(Evenement.reussite("FORMULAIRE_AFFECTE", "mission", idMission,
                    Map.of("mission", mission.code(), "formulaire", code), idAuteur));
            return new Reference(idVersion, code);
        });
    }

    // ------------------------------------------------------------------ vérifications communes

    private MissionAEnregistrer missionValidee(DonneesMission d, UUID idProjetConnu) {
        exigerDatesOrdonnees(d.dateDebutPrevue(), d.dateFinPrevue());
        UUID idProjet = idProjetConnu != null ? idProjetConnu : projet(d.codeProjet());
        return new MissionAEnregistrer(idProjet, null, ErreurMetier.exigerTexte(d.nom(), "nom"),
                ErreurMetier.exigerTexte(d.typeMission(), "typeMission"), texteOuNull(d.zone()),
                texteOuNull(d.objectif()), d.dateDebutPrevue(), d.dateFinPrevue());
    }

    private UUID projet(String codeProjet) {
        String code = ErreurMetier.exigerTexte(codeProjet, "codeProjet");
        return depot.idProjet(code).orElseThrow(() -> ErreurMetier.introuvable("Projet introuvable : " + code));
    }

    private MissionLue missionModifiable(UUID idMission) {
        MissionLue m = depot.verrouillerMission(idMission)
                .orElseThrow(() -> ErreurMetier.introuvable("Mission introuvable : " + idMission));
        if ("cloturee".equals(m.statut())) {
            throw ErreurMetier.conflit("La mission " + m.code() + " est clôturée : plus aucune modification possible");
        }
        return m;
    }

    private MissionLue missionAuStatut(UUID idMission, String statutAttendu, String action) {
        MissionLue m = depot.verrouillerMission(idMission)
                .orElseThrow(() -> ErreurMetier.introuvable("Mission introuvable : " + idMission));
        if (!statutAttendu.equals(m.statut())) {
            throw ErreurMetier.conflit("La mission " + m.code() + " ne peut pas être " + action
                    + " depuis le statut « " + m.statut() + " »");
        }
        return m;
    }

    private static void exigerDatesOrdonnees(LocalDate debut, LocalDate fin) {
        if (debut != null && fin != null && fin.isBefore(debut)) {
            throw ErreurMetier.demandeInvalide("La date de fin doit être postérieure ou égale à la date de début");
        }
    }

    private static void exigerCoordonnees(BigDecimal latitude, BigDecimal longitude) {
        if ((latitude == null) != (longitude == null)) {
            throw ErreurMetier.demandeInvalide("Latitude et longitude vont ensemble : renseigner les deux ou aucune");
        }
        if (latitude != null && (latitude.abs().compareTo(BigDecimal.valueOf(90)) > 0
                || longitude.abs().compareTo(BigDecimal.valueOf(180)) > 0)) {
            throw ErreurMetier.demandeInvalide("Coordonnées hors limites (latitude ±90, longitude ±180)");
        }
    }

    private static String roleDEquipe(String role) {
        String code = ErreurMetier.exigerTexte(role, "role").toUpperCase();
        if (!ROLES_D_EQUIPE.contains(code)) {
            throw ErreurMetier.demandeInvalide("Rôle d'équipe inconnu : " + role + ". Valeurs possibles : " + ROLES_D_EQUIPE);
        }
        return code;
    }

    private static int anneeDe(LocalDate date) {
        return date != null ? date.getYear() : Year.now().getValue();
    }

    private static long nombre(Object valeur) {
        return valeur instanceof Number n ? n.longValue() : 0;
    }

    private static String texteOuNull(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }
}
