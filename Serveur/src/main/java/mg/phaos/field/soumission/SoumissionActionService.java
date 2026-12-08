package mg.phaos.field.soumission;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import mg.phaos.field.commun.ErreurMetier;
import mg.phaos.field.commun.JournalAudit;
import mg.phaos.field.commun.JournalAudit.Evenement;
import mg.phaos.field.commun.Utilisateurs;
import mg.phaos.field.kobo.KoboClient;
import mg.phaos.field.soumission.SoumissionActionDepot.AnomalieLue;
import mg.phaos.field.soumission.SoumissionActionDepot.NouvelleCorrection;
import mg.phaos.field.soumission.SoumissionActionDepot.SoumissionVerrouillee;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Process P2 : règles des actions du superviseur sur une soumission.
 * <ul>
 *   <li>Corriger un champ : la valeur brute ne change jamais (RG-01) ; la correction garde avant / après, motif, auteur.</li>
 *   <li>Résoudre ou ignorer une anomalie, avec un motif.</li>
 *   <li>Valider : refusé tant qu'une anomalie est ouverte (RG-05) ; la soumission est ensuite verrouillée.</li>
 *   <li>Rejeter : motif obligatoire.</li>
 * </ul>
 * Effets de bord, dans cet ordre : 1) la décision est enregistrée en base dans une transaction ;
 * 2) après la validation de la transaction seulement, le statut est envoyé à Kobo. Un échec côté Kobo
 * n'annule pas la décision : il est signalé dans la réponse et dans le journal d'audit.
 */
@Service
public class SoumissionActionService {

    private static final Logger log = LoggerFactory.getLogger(SoumissionActionService.class);
    private static final Set<String> STATUTS_MODIFIABLES = Set.of("a_verifier", "corrige");

    private final SoumissionActionDepot depot;
    private final TransactionTemplate transaction;
    private final KoboClient kobo;
    private final JournalAudit journal;
    private final Utilisateurs utilisateurs;

    public SoumissionActionService(SoumissionActionDepot depot, TransactionTemplate transaction, KoboClient kobo,
                                   JournalAudit journal, Utilisateurs utilisateurs) {
        this.depot = depot;
        this.transaction = transaction;
        this.kobo = kobo;
        this.journal = journal;
        this.utilisateurs = utilisateurs;
    }

    // ------------------------------------------------------------------ demandes et résultats (immuables)

    public record DemandeCorrection(UUID idSoumission, String champ, String valeur, String motif, UUID idAnomalie) {}

    public record CorrectionEnregistree(UUID idCorrection, String reference, String champ, String valeurAvant,
                                        String valeurApres, UUID anomalieResolue, String statut) {}

    public enum Traitement {
        RESOUDRE("resolue", "résolue", "ANOMALIE_RESOLUE"),
        IGNORER("ignoree", "ignorée", "ANOMALIE_IGNOREE");

        final String statut;
        final String libelle;
        final String actionAudit;

        Traitement(String statut, String libelle, String actionAudit) {
            this.statut = statut;
            this.libelle = libelle;
            this.actionAudit = actionAudit;
        }
    }

    public record AnomalieTraitee(UUID idAnomalie, String codeRegle, String statut, String reference,
                                  int anomaliesOuvertesRestantes) {}

    public record DecisionPrise(UUID idSoumission, String reference, String statut, String kobo) {}

    /** Décision enregistrée en base, en attente d'envoi à Kobo. */
    private record DecisionEnBase(SoumissionVerrouillee soumission, String nouveauStatut, UUID idAuteur) {}

    // ------------------------------------------------------------------ corriger

    public CorrectionEnregistree corriger(DemandeCorrection demande, String auteur) {
        String champ = ErreurMetier.exigerTexte(demande.champ(), "champ");
        String motif = ErreurMetier.exigerTexte(demande.motif(), "motif");
        if (demande.valeur() == null) {
            throw ErreurMetier.demandeInvalide("Le champ « valeur » est obligatoire (chaîne vide acceptée)");
        }
        return transaction.execute(t -> enregistrerCorrection(demande, champ, motif, utilisateurs.idActif(auteur)));
    }

    private CorrectionEnregistree enregistrerCorrection(DemandeCorrection demande, String champ, String motif, UUID idAuteur) {
        SoumissionVerrouillee soumission = soumissionModifiable(demande.idSoumission());
        exigerChampConnu(soumission.id(), champ);
        if (demande.idAnomalie() != null) {
            anomalieOuverte(demande.idAnomalie(), soumission.id());
        }
        String avant = depot.valeurActuelle(soumission.id(), champ);
        UUID idCorrection = depot.enregistrerCorrection(new NouvelleCorrection(
                champ, avant, demande.valeur(), motif, soumission.id(), idAuteur, demande.idAnomalie()));
        if (demande.idAnomalie() != null) {
            depot.clore(demande.idAnomalie(), Traitement.RESOUDRE.statut);
        }
        passerACorrige(soumission, "Correction de " + champ + " : " + motif, idAuteur);
        journal.enregistrer(Evenement.reussite("CORRECTION", "soumission", soumission.id(),
                Map.of("champ", champ, "avant", avant == null ? "" : avant, "apres", demande.valeur(), "motif", motif),
                idAuteur));
        return new CorrectionEnregistree(idCorrection, soumission.reference(), champ, avant, demande.valeur(),
                demande.idAnomalie(), "corrige");
    }

    private void exigerChampConnu(UUID idSoumission, String champ) {
        if (!depot.champExiste(idSoumission, champ)) {
            throw ErreurMetier.demandeInvalide("Champ inconnu dans cette soumission : " + champ
                    + " (utiliser le nom complet, ex. grp_localisation/superficie, donné par GET /api/soumissions/{id})");
        }
    }

    private void passerACorrige(SoumissionVerrouillee soumission, String commentaire, UUID idAuteur) {
        if (!"corrige".equals(soumission.statut())) {
            depot.changerStatut(soumission.id(), soumission.statut(), "corrige", commentaire, idAuteur);
        }
    }

    // ------------------------------------------------------------------ anomalies

    public AnomalieTraitee traiterAnomalie(UUID idAnomalie, Traitement traitement, String motif, String auteur) {
        String motifSaisi = ErreurMetier.exigerTexte(motif, "motif");
        return transaction.execute(t -> enregistrerTraitement(idAnomalie, traitement, motifSaisi, utilisateurs.idActif(auteur)));
    }

    private AnomalieTraitee enregistrerTraitement(UUID idAnomalie, Traitement traitement, String motif, UUID idAuteur) {
        AnomalieLue lue = depot.anomalie(idAnomalie)
                .orElseThrow(() -> ErreurMetier.introuvable("Anomalie introuvable : " + idAnomalie));
        SoumissionVerrouillee soumission = soumissionModifiable(lue.idSoumission());
        AnomalieLue anomalie = anomalieOuverte(idAnomalie, soumission.id());
        depot.clore(idAnomalie, traitement.statut);
        depot.ajouterHistorique(soumission.id(), soumission.statut(), soumission.statut(),
                anomalie.codeRegle() + " " + traitement.libelle + " : " + motif, idAuteur);
        journal.enregistrer(Evenement.reussite(traitement.actionAudit, "soumission", soumission.id(),
                Map.of("anomalie", idAnomalie.toString(), "regle", anomalie.codeRegle(), "motif", motif), idAuteur));
        return new AnomalieTraitee(idAnomalie, anomalie.codeRegle(), traitement.statut, soumission.reference(),
                depot.anomaliesOuvertes(soumission.id()));
    }

    // ------------------------------------------------------------------ valider / rejeter

    public DecisionPrise valider(UUID idSoumission, String commentaire, String auteur) {
        String texte = "Validée et verrouillée" + (commentaire == null || commentaire.isBlank() ? "" : " : " + commentaire.trim());
        DecisionEnBase decision = transaction.execute(t -> {
            UUID idAuteur = utilisateurs.idActif(auteur);
            SoumissionVerrouillee soumission = soumissionModifiable(idSoumission);
            exigerAucuneAnomalieOuverte(soumission);
            return enregistrerDecision(soumission, "valide", "VALIDATION", texte, idAuteur);
        });
        return envoyerAKobo(decision, "validation_status_approved");
    }

    public DecisionPrise rejeter(UUID idSoumission, String motif, String auteur) {
        String motifSaisi = ErreurMetier.exigerTexte(motif, "motif");
        DecisionEnBase decision = transaction.execute(t -> {
            UUID idAuteur = utilisateurs.idActif(auteur);
            SoumissionVerrouillee soumission = soumissionModifiable(idSoumission);
            return enregistrerDecision(soumission, "rejete", "REJET", "Rejetée : " + motifSaisi, idAuteur);
        });
        return envoyerAKobo(decision, "validation_status_not_approved");
    }

    private void exigerAucuneAnomalieOuverte(SoumissionVerrouillee soumission) {
        int ouvertes = depot.anomaliesOuvertes(soumission.id());
        if (ouvertes > 0) {
            throw ErreurMetier.conflit("RG-05 : validation impossible, " + ouvertes
                    + " anomalie(s) encore ouverte(s). Résoudre ou ignorer chaque anomalie avec un motif.");
        }
    }

    private DecisionEnBase enregistrerDecision(SoumissionVerrouillee soumission, String nouveauStatut,
                                               String actionAudit, String commentaire, UUID idAuteur) {
        depot.changerStatut(soumission.id(), soumission.statut(), nouveauStatut, commentaire, idAuteur);
        journal.enregistrer(Evenement.reussite(actionAudit, "soumission", soumission.id(),
                Map.of("commentaire", commentaire), idAuteur));
        return new DecisionEnBase(soumission, nouveauStatut, idAuteur);
    }

    /** Envoie la décision à Kobo puis la relit ; le résultat (ok / écart / échec) est tracé et renvoyé. */
    private DecisionPrise envoyerAKobo(DecisionEnBase decision, String uidStatutKobo) {
        SoumissionVerrouillee s = decision.soumission();
        String etat = etatEnvoiKobo(s, uidStatutKobo);
        Map<String, String> details = Map.of("statut_kobo", uidStatutKobo, "resultat", etat);
        journal.enregistrer("ok".equals(etat)
                ? Evenement.reussite("STATUT_KOBO", "soumission", s.id(), details, decision.idAuteur())
                : Evenement.echec("STATUT_KOBO", "soumission", s.id(), details, decision.idAuteur()));
        return new DecisionPrise(s.id(), s.reference(), decision.nouveauStatut(), etat);
    }

    private String etatEnvoiKobo(SoumissionVerrouillee s, String uidStatutKobo) {
        if (s.idKobo() == null) {
            return "non envoyé : _id Kobo inconnu";
        }
        try {
            String relu = kobo.changerStatutValidation(s.uidFormulaire(), s.idKobo(), uidStatutKobo);
            return uidStatutKobo.equals(relu) ? "ok" : "écart : Kobo indique " + relu;
        } catch (RuntimeException e) {
            log.warn("Statut Kobo non mis à jour pour {} : {}", s.reference(), e.getMessage());
            return "échec : " + e.getClass().getSimpleName();
        }
    }

    // ------------------------------------------------------------------ vérifications communes

    private SoumissionVerrouillee soumissionModifiable(UUID idSoumission) {
        SoumissionVerrouillee s = depot.verrouiller(idSoumission)
                .orElseThrow(() -> ErreurMetier.introuvable("Soumission introuvable : " + idSoumission));
        if (!STATUTS_MODIFIABLES.contains(s.statut())) {
            throw ErreurMetier.conflit("Action impossible sur " + s.reference() + " : " + raisonNonModifiable(s.statut()));
        }
        return s;
    }

    private static String raisonNonModifiable(String statut) {
        return switch (statut) {
            case "valide" -> "elle est validée et verrouillée";
            case "rejete" -> "elle est rejetée";
            case "collecte" -> "elle n'est pas encore contrôlée (POST /api/controles/en-attente)";
            default -> "son statut est " + statut;
        };
    }

    /** L'anomalie doit appartenir à la soumission et être encore ouverte. */
    private AnomalieLue anomalieOuverte(UUID idAnomalie, UUID idSoumission) {
        AnomalieLue a = depot.anomalie(idAnomalie)
                .filter(lue -> lue.idSoumission().equals(idSoumission))
                .orElseThrow(() -> ErreurMetier.introuvable("Anomalie introuvable pour cette soumission : " + idAnomalie));
        if (!"ouverte".equals(a.statut())) {
            throw ErreurMetier.conflit("Anomalie déjà traitée (statut " + a.statut() + ")");
        }
        return a;
    }
}
