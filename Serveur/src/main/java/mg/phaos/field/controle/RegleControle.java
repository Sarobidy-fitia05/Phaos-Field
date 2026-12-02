package mg.phaos.field.controle;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.UUID;

/** Une ligne de phaos.regle_controle. parametres n'est jamais null (objet vide si la colonne est vide). */
public record RegleControle(UUID id, String code, String libelle, String type, String champ,
                            JsonNode parametres, String gravite) {}
