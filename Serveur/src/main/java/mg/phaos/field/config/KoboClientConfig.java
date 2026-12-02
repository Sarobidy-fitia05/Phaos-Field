package mg.phaos.field.config;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Client HTTP vers l'API Kobo v2 : l'en-tête « Authorization: Token ... » est ajouté à chaque appel.
 * Client HTTP de Java (java.net.http) : il gère la méthode PATCH, nécessaire pour renvoyer le statut
 * de validation à Kobo (l'ancien client HttpURLConnection ne la gère pas), et suit les redirections.
 */
@Configuration
public class KoboClientConfig {

    @Bean
    RestClient koboRestClient(RestClient.Builder builder, KoboProperties props) {
        var timeout = Duration.ofSeconds(props.timeoutSecondes() > 0 ? props.timeoutSecondes() : 30);
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(timeout);
        return builder
                .baseUrl(props.baseUrl())
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Token " + props.token())
                .defaultHeader(HttpHeaders.ACCEPT, "application/json")
                .requestFactory(factory)
                .build();
    }
}
