package mg.phaos.field.export;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Mise en forme CSV des lignes d'export. Fonctions pures : aucune base de données, aucun effet de bord,
 * donc testables directement (voir FormatCsvTest).
 * Format : séparateur « ; », fins de ligne CRLF, UTF-8 avec BOM, pour une ouverture directe dans Excel en français.
 */
public final class FormatCsv {

    static final String BOM = "﻿";
    static final List<String> COLONNES_FIXES = List.of("reference", "mission", "site", "unite", "enqueteur",
            "version", "fin_saisie", "latitude", "longitude", "precision_gps");

    private FormatCsv() {}

    /** Le fichier complet : en-tête (colonnes fixes + toutes les questions rencontrées), puis une ligne par soumission. */
    public static String construire(List<LigneExport> lignes) {
        List<String> questions = questionsDe(lignes);
        StringBuilder csv = new StringBuilder(BOM);
        ajouterLigne(csv, enTete(questions));
        lignes.forEach(l -> ajouterLigne(csv, cellules(l, questions)));
        return csv.toString();
    }

    /** Union des questions de toutes les lignes, dans l'ordre de première apparition. */
    static List<String> questionsDe(List<LigneExport> lignes) {
        Set<String> questions = new LinkedHashSet<>();
        lignes.forEach(l -> questions.addAll(l.reponses().keySet()));
        return List.copyOf(questions);
    }

    private static List<String> enTete(List<String> questions) {
        List<String> entete = new ArrayList<>(COLONNES_FIXES);
        entete.addAll(questions);
        return entete;
    }

    private static List<String> cellules(LigneExport l, List<String> questions) {
        List<String> c = new ArrayList<>(List.of(texte(l.reference()), texte(l.mission()), texte(l.site()),
                texte(l.unite()), texte(l.enqueteur()), texte(l.version()), texte(l.finSaisie()),
                texte(l.latitude()), texte(l.longitude()), texte(l.precisionGps())));
        questions.forEach(q -> c.add(l.reponses().getOrDefault(q, "")));
        return c;
    }

    private static void ajouterLigne(StringBuilder csv, List<String> cellules) {
        csv.append(String.join(";", cellules.stream().map(FormatCsv::echapper).toList())).append("\r\n");
    }

    /** Entoure de guillemets une valeur qui contient « ; », un guillemet ou un retour à la ligne. */
    static String echapper(String valeur) {
        String v = texte(valeur);
        boolean aProteger = v.contains(";") || v.contains("\"") || v.contains("\n") || v.contains("\r");
        return aProteger ? "\"" + v.replace("\"", "\"\"") + "\"" : v;
    }

    private static String texte(String v) {
        return v == null ? "" : v;
    }
}
