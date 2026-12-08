package mg.phaos.field.mission;

import java.util.regex.Pattern;

/**
 * Règles de nommage du référentiel (dossier de conception, cas pilote). Fonctions pures, testées par CodesReferentielTest.
 * <ul>
 *   <li>Projet : PRJ-AAAA-NNN (ex. PRJ-2026-001)</li>
 *   <li>Mission : MIS-AAAA-NNN (ex. MIS-2026-001)</li>
 *   <li>Site : 3 lettres de la ville + 3 chiffres (ex. TNR-001)</li>
 *   <li>Équipe : EQ-NN, numérotée dans sa mission (ex. EQ-01)</li>
 * </ul>
 */
public final class CodesReferentiel {

    private static final Pattern CODE_SITE = Pattern.compile("^[A-Z]{3}-\\d{3}$");

    private CodesReferentiel() {}

    public static String codeProjet(int annee, int numero) {
        return String.format("PRJ-%04d-%03d", annee, numero);
    }

    public static String codeMission(int annee, int numero) {
        return String.format("MIS-%04d-%03d", annee, numero);
    }

    public static String codeEquipe(int numero) {
        return String.format("EQ-%02d", numero);
    }

    public static boolean codeSiteValide(String code) {
        return code != null && CODE_SITE.matcher(code).matches();
    }
}
