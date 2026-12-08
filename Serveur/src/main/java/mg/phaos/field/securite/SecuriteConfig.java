package mg.phaos.field.securite;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Sécurité de PHAOS FIELD (MVP).
 * <ul>
 *   <li>Interface : connexion par la page /login.html (email + mot de passe), session du navigateur.</li>
 *   <li>Postman et outils : HTTP Basic (Authorization → Basic Auth) avec les mêmes identifiants.</li>
 *   <li>Mots de passe : hachés en BCrypt dans utilisateur.mot_de_passe_hash, jamais en clair.</li>
 *   <li>CSRF : jeton dans le cookie XSRF-TOKEN, renvoyé par l'interface dans l'en-tête X-XSRF-TOKEN.
 *       Les appels en HTTP Basic (en-tête Authorization) en sont dispensés : un navigateur ne les envoie pas seul.</li>
 *   <li>Administration des comptes (/api/admin/**) : rôle ADMIN uniquement.</li>
 *   <li>Préparation des missions (projets, missions, sites, équipes, formulaires) : ADMIN, DATA_MANAGER, CHEF_MISSION.</li>
 *   <li>Droits : lecture pour tout utilisateur connecté ; actions de supervision et imports pour
 *       ADMIN, DATA_MANAGER, CHEF_MISSION, SUPERVISEUR ; export en plus pour DIRECTION et ANALYSTE.</li>
 * </ul>
 */
@Configuration
public class SecuriteConfig {

    private static final String[] SUPERVISION = {"ADMIN", "DATA_MANAGER", "CHEF_MISSION", "SUPERVISEUR"};
    private static final String[] PREPARATION = {"ADMIN", "DATA_MANAGER", "CHEF_MISSION"};
    private static final String[] EXPORT = {"ADMIN", "DATA_MANAGER", "CHEF_MISSION", "SUPERVISEUR", "DIRECTION", "ANALYSTE"};

    @Bean
    SecurityFilterChain chaine(HttpSecurity http) throws Exception {
        http
            .authorizeHttpRequests(a -> a
                .requestMatchers("/login.html", "/app.css", "/favicon.ico", "/error", "/actuator/health").permitAll()
                .requestMatchers("/api/admin/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/soumissions/*/corrections", "/api/soumissions/*/valider",
                        "/api/soumissions/*/rejeter", "/api/anomalies/**").hasAnyRole(SUPERVISION)
                .requestMatchers(HttpMethod.POST, "/api/imports/**", "/api/controles/**", "/api/drive/**").hasAnyRole(SUPERVISION)
                .requestMatchers("/api/exports/csv", "/api/exports/json").hasAnyRole(EXPORT)
                .requestMatchers(HttpMethod.POST, "/api/projets", "/api/missions/**", "/api/sites", "/api/equipes/**",
                        "/api/formulaires").hasAnyRole(PREPARATION)
                .requestMatchers(HttpMethod.PUT, "/api/missions/**").hasAnyRole(PREPARATION)
                .anyRequest().authenticated())
            .formLogin(f -> f
                .loginPage("/login.html")
                .loginProcessingUrl("/login")
                .usernameParameter("email")
                .passwordParameter("motdepasse")
                .defaultSuccessUrl("/", true)
                .failureUrl("/login.html?erreur")
                .permitAll())
            .logout(l -> l.logoutUrl("/logout").logoutSuccessUrl("/login.html?deconnecte"))
            .httpBasic(Customizer.withDefaults())
            // Pour l'API, une requête non connectée reçoit 401 (pas une redirection vers la page de connexion)
            .exceptionHandling(e -> e.defaultAuthenticationEntryPointFor(
                    new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED), new AntPathRequestMatcher("/api/**")))
            .csrf(c -> c
                .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
                .ignoringRequestMatchers(r -> r.getHeader("Authorization") != null))
            .addFilterAfter(new CsrfCookieFilter(), BasicAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    PasswordEncoder encodeur() {
        return new BCryptPasswordEncoder();
    }

    /** Charge le jeton CSRF à chaque requête pour que le cookie XSRF-TOKEN soit toujours présent. */
    static final class CsrfCookieFilter extends OncePerRequestFilter {
        @Override
        protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                throws ServletException, IOException {
            CsrfToken jeton = (CsrfToken) req.getAttribute(CsrfToken.class.getName());
            if (jeton != null) {
                jeton.getToken();
            }
            chain.doFilter(req, res);
        }
    }
}
