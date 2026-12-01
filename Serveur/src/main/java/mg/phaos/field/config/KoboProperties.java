package mg.phaos.field.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Paramètres d'accès à KoboToolbox, lus depuis les variables d'environnement. */
@Validated
@ConfigurationProperties(prefix = "kobo")
public record KoboProperties(
        @NotBlank String baseUrl,
        @NotBlank(message = "La variable d'environnement KOBO_TOKEN est obligatoire") String token,
        int timeoutSecondes) {
}
