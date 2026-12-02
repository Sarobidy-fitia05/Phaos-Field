package mg.phaos.field.importation;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Lecture d'une soumission Kobo (un élément de "results" de /data/).
 * Les questions d'un groupe arrivent sous la forme "groupe/question" : on les cherche donc par la fin du nom.
 * Cette classe ne fait que lire le JSON ; elle ne le modifie jamais (RG-01).
 */
public record SoumissionKobo(
        String instanceId,
        Long idKobo,
        String versionKobo,
        String codeMission,
        String codeSite,
        String compteKobo,
        OffsetDateTime debutSaisie,
        OffsetDateTime finSaisie,
        OffsetDateTime dateSoumissionKobo,
        BigDecimal latitude,
        BigDecimal longitude,
        BigDecimal precisionGps,
        String identifiantAppareil,
        List<Piece> pieces) {

    /** Une pièce jointe (photo) déclarée dans _attachments. */
    public record Piece(String champ, String nomFichier, String typeMime, String urlKobo) {}

    public static SoumissionKobo depuis(JsonNode s) {
        String instance = texte(s, "meta/instanceID");
        if (instance == null) {
            instance = texte(s, "_uuid") != null ? "uuid:" + texte(s, "_uuid") : null;
        }
        String compte = texte(s, "_submitted_by");
        if (compte == null) {
            compte = champ(s, "username");   // métadonnée "username" du formulaire, si l'envoi est anonyme
        }

        BigDecimal lat = null, lon = null, precision = null;
        JsonNode geo = s.get("_geolocation");
        if (geo != null && geo.isArray() && geo.size() == 2 && geo.get(0).isNumber() && geo.get(1).isNumber()) {
            lat = geo.get(0).decimalValue();
            lon = geo.get(1).decimalValue();
        }
        String gps = champ(s, "gps_site");   // "lat lon altitude précision"
        if (gps != null) {
            String[] p = gps.trim().split("\\s+");
            if (lat == null && p.length >= 2) {
                lat = nombre(p[0]);
                lon = nombre(p[1]);
            }
            if (p.length >= 4) {
                precision = nombre(p[3]);
            }
        }

        List<Piece> pieces = new ArrayList<>();
        JsonNode att = s.get("_attachments");
        if (att != null && att.isArray()) {
            for (JsonNode a : att) {
                String nom = texte(a, "media_file_basename");
                if (nom == null) {
                    String complet = texte(a, "filename");
                    nom = complet == null ? null : complet.substring(complet.lastIndexOf('/') + 1);
                }
                if (nom == null) {
                    continue;
                }
                String question = texte(a, "question_xpath");
                pieces.add(new Piece(question == null ? "inconnu" : question, nom,
                        texte(a, "mimetype"), texte(a, "download_url")));
            }
        }

        return new SoumissionKobo(
                instance,
                s.hasNonNull("_id") ? s.get("_id").asLong() : null,
                texte(s, "__version__"),
                champ(s, "code_mission"),
                champ(s, "code_site"),
                compte,
                date(champ(s, "start")),
                date(champ(s, "end")),
                date(texte(s, "_submission_time")),
                lat, lon, precision,
                champ(s, "deviceid"),
                pieces);
    }

    /** Valeur d'une question, qu'elle soit à la racine ("code_site") ou dans un groupe ("identification/code_site"). */
    public static String champ(JsonNode s, String question) {
        String direct = texte(s, question);
        if (direct != null) {
            return direct;
        }
        Iterator<Map.Entry<String, JsonNode>> it = s.fields();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> e = it.next();
            if (e.getKey().endsWith("/" + question) && e.getValue().isValueNode() && !e.getValue().isNull()) {
                String v = e.getValue().asText().trim();
                return v.isEmpty() ? null : v;
            }
        }
        return null;
    }

    private static String texte(JsonNode n, String cle) {
        JsonNode v = n.get(cle);
        if (v == null || v.isNull() || !v.isValueNode()) {
            return null;
        }
        String t = v.asText().trim();
        return t.isEmpty() ? null : t;
    }

    /** Dates Kobo : "2026-11-21T09:42:10.123+03:00" (start, end) ou "2026-11-21T15:05:00" en UTC (_submission_time). */
    static OffsetDateTime date(String v) {
        if (v == null) {
            return null;
        }
        try {
            return OffsetDateTime.parse(v);
        } catch (DateTimeParseException e) {
            try {
                return LocalDateTime.parse(v).atOffset(ZoneOffset.UTC);
            } catch (DateTimeParseException e2) {
                return null;
            }
        }
    }

    private static BigDecimal nombre(String v) {
        try {
            return new BigDecimal(v);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
