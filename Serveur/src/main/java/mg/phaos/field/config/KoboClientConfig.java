package mg.phaos.field.config;

import java.time.Duration;
import org.springframework.boot.web.client.ClientHttpRequestFactories;
import org.springframework.boot.web.client.ClientHttpRequestFactorySettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;

/** Client HTTP vers l'API Kobo v2 : l'en-tête « Authorization: Token ... » est ajouté à chaque appel. */
@Configuration
public class KoboClientConfig {

    @Bean
    RestClient koboRestClient(RestClient.Builder builder, KoboProperties props) {
        var timeout = Duration.ofSeconds(props.timeoutSecondes() > 0 ? props.timeoutSecondes() : 30);
        var settings = ClientHttpRequestFactorySettings.DEFAULTS
                .withConnectTimeout(timeout)
                .withReadTimeout(timeout);
        return builder
                .baseUrl(props.baseUrl())
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Token " + props.token())
                .defaultHeader(HttpHeaders.ACCEPT, "application/json")
                .requestFactory(ClientHttpRequestFactories.get(settings))
                .build();
    }
}
