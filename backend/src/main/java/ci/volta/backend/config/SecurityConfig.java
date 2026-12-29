package ci.volta.backend.config;

import ci.volta.backend.security.SessionAuthFilter;
import ci.volta.backend.service.AuthService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

/**
 * Configuration de sécurité.
 *
 * Le SessionAuthFilter est indispensable : sans lui, la règle
 * anyRequest().authenticated() n'avait aucun moyen d'être satisfaite, puisque
 * rien ne peuplait le contexte de sécurité à partir du jeton.
 *
 * Les règles ci-dessous constituent une première barrière par rôle. Elles ne
 * suffisent pas : savoir qu'un appelant est SUPPLIER ne dit pas que la
 * ressource visée est la sienne. Le contrôle de propriété est fait dans le
 * service, au plus près de la donnée.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final SessionAuthFilter sessionAuthFilter;
    private final String allowedOrigins;

    public SecurityConfig(AuthService authService,
                          @Value("${volta.cors.allowed-origins:http://localhost:5173,http://localhost:3000}")
                          String allowedOrigins) {
        // Instancié ici plutôt qu'injecté : le filtre n'est pas un bean, afin de
        // n'exister que dans la chaîne de sécurité.
        this.sessionAuthFilter = new SessionAuthFilter(authService);
        this.allowedOrigins = allowedOrigins;
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            // Sans cookie de session, il n'y a pas de requête intersite à forger :
            // le jeton voyage dans un en-tête que le navigateur n'ajoute pas seul.
            .csrf(csrf -> csrf.disable())
            .cors(cors -> {})
            .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))

            .authorizeHttpRequests(authz -> authz
                // --- Public ---
                .requestMatchers("/api/auth/register", "/api/auth/login").permitAll()
                // Parcours sans session : code d'inscription et mot de passe oublié.
                .requestMatchers(HttpMethod.POST, "/api/auth/signup/status", "/api/auth/signup/resend",
                                 "/api/auth/signup/verify").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/auth/password/start", "/api/auth/password/email",
                                 "/api/auth/password/resend", "/api/auth/password/verify",
                                 "/api/auth/password/reset").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/categories").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/equipment").permitAll()
                // Photos d'engins : servies à quiconque consulte le catalogue,
                // au même titre que les fiches produit elles-mêmes.
                .requestMatchers(HttpMethod.GET, "/uploads/equipment/**").permitAll()
                // Les pièces d'inspection ne sont pas publiques : elles portent
                // les papiers de douane du fournisseur. Réservées à ceux qui
                // travaillent le dossier.
                .requestMatchers(HttpMethod.GET, "/uploads/inspections/**").hasAnyRole("TECHNICAL", "ADMIN", "SUPPLIER")
                .requestMatchers(HttpMethod.GET, "/uploads/documents/**").authenticated()
                .requestMatchers(HttpMethod.POST, "/api/inspections/files").hasAnyRole("TECHNICAL", "ADMIN")
                // Volta Market : la vitrine se consulte et une offre se demande
                // sans compte. « mine » est exclu de la règle publique par sa
                // propre ligne, plus bas.
                .requestMatchers(HttpMethod.GET, "/api/market/listings/mine").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/market/listings", "/api/market/listings/*").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/market/listings/*/requests").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/market/requests/track/*").permitAll()

                // Un avis se lit avant d'avoir un compte : c'est même à ce
                // moment-là qu'il sert. L'écriture, elle, exige d'avoir loué
                // la machine — le service le vérifie dans les réservations.
                .requestMatchers(HttpMethod.GET, "/api/equipment/*/reviews",
                                 "/api/equipment/reviews/summaries").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/equipment/*/reviews").hasRole("CLIENT")

                // Le compteur se lit sans compte — c'est un signal public.
                // Voter en exige un : un compteur anonyme se gonfle en
                // rechargeant la page.
                .requestMatchers(HttpMethod.GET, "/api/equipment/likes").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/equipment/*/like").authenticated()

                // Le prix plancher appartient au fournisseur qui l'a fixé ;
                // l'administration le voit pour négocier. Jamais le client.
                .requestMatchers("/api/equipment/*/price-floor").hasAnyRole("SUPPLIER", "ADMIN")
                // Parcours publics (location, achat libre, technicien, candidature…) :
                // dépôt et suivi sans compte, comme Volta Market. La console qui les
                // traite vit sous /api/admin/requests, déjà couverte par la règle
                // « /api/admin/** » plus bas.
                .requestMatchers(HttpMethod.POST, "/api/public/requests").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/public/requests/track/*").permitAll()
                // Code de vérification d'une demande : la référence et le secret
                // de suivi tiennent lieu de compte (contrôlés par le service).
                .requestMatchers("/api/public/requests/*/otp", "/api/public/requests/*/otp/*").permitAll()
                .requestMatchers("/actuator/health").permitAll()
                // Spring redirige vers /error après une exception du contrôleur.
                // Protéger cette route ferait répondre 401 à la place du statut
                // réellement levé — un 404 ou un 409 deviendrait un 401.
                .requestMatchers("/error").permitAll()
                .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()

                // --- Comptes ---
                // Créer un compte ou changer un rôle relève de l'administration.
                .requestMatchers(HttpMethod.POST, "/api/users").hasRole("ADMIN")
                .requestMatchers(HttpMethod.DELETE, "/api/users/*").hasRole("ADMIN")
                .requestMatchers(HttpMethod.DELETE, "/api/market/listings/*").hasAnyRole("SUPPLIER", "ADMIN")
                // La consultation reste ouverte aux utilisateurs identifiés :
                // l'application a besoin de l'annuaire — le technicien doit
                // nommer le propriétaire de l'engin qu'il inspecte, le client le
                // loueur qui lui répond. Les coordonnées, elles, sont retirées
                // de la réponse pour tout le monde sauf l'administration
                // (VoltaService.listVisibleUsers), et la modification est
                // contrôlée pièce par pièce dans le service.
                .requestMatchers("/api/admin/**").hasRole("ADMIN")
                // Contrats PDF : chacun les siens ; le service refuse ceux des autres.
                .requestMatchers(HttpMethod.GET, "/api/me/contracts", "/api/contracts/*/pdf").authenticated()

                // Signer son propre contrat. Les deux rôles que ses clauses
                // lient ; le service écarte ensuite le particulier, qui porte
                // lui aussi le rôle CLIENT mais n'est tenu à rien.
                .requestMatchers(HttpMethod.POST, "/api/me/contract").hasAnyRole("CLIENT", "SUPPLIER")
                .requestMatchers(HttpMethod.POST, "/api/me/contract/email").hasAnyRole("CLIENT", "SUPPLIER")
                .requestMatchers(HttpMethod.GET, "/api/public/societe").permitAll()

                // Le dossier d'entreprise : son propriétaire le dépose et le
                // relit. Rien d'autre ne passe par là — l'administration lit
                // les pièces par /api/admin, avec la trace que cela laisse.
                .requestMatchers("/api/me/documents").hasAnyRole("CLIENT", "SUPPLIER")

                // --- Demandes de parcours : qui agit à quel moment ---
                // Le rôle ouvre la porte, le service vérifie ensuite que le
                // dossier est bien celui de l'appelant : un fournisseur a le
                // droit de chiffrer, pas de chiffrer la demande d'un autre.
                .requestMatchers(HttpMethod.GET, "/api/supplier/requests").hasRole("SUPPLIER")
                .requestMatchers(HttpMethod.POST, "/api/requests/*/propose",
                                 "/api/requests/*/start",
                                 "/api/requests/*/complete").hasAnyRole("SUPPLIER", "ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/requests/*/response").hasAnyRole("CLIENT", "ADMIN")

                // Les preuves d'un dossier. Le rôle ouvre la porte ; le service
                // vérifie ensuite que le dossier est bien celui de l'appelant —
                // une règle d'accès ne sait pas à qui appartient un dossier.
                .requestMatchers(HttpMethod.POST, "/api/requests/*/proofs").hasAnyRole("SUPPLIER", "ADMIN")
                .requestMatchers(HttpMethod.GET, "/api/requests/*/proofs",
                                 "/api/requests/proofs/*/file").authenticated()

                // --- Catalogue : consultation ouverte, écriture réservée ---
                .requestMatchers(HttpMethod.POST, "/api/equipment/photos").hasAnyRole("SUPPLIER", "ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/equipment/documents").hasAnyRole("SUPPLIER", "ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/equipment").hasAnyRole("SUPPLIER", "ADMIN")
                .requestMatchers(HttpMethod.PUT, "/api/equipment/**").hasAnyRole("SUPPLIER", "ADMIN")
                .requestMatchers(HttpMethod.DELETE, "/api/equipment/**").hasAnyRole("SUPPLIER", "ADMIN")
                .requestMatchers("/api/equipment/*/submit", "/api/equipment/*/for-rent").hasAnyRole("SUPPLIER", "ADMIN")
                .requestMatchers("/api/equipment/*/publish",
                                 "/api/equipment/*/unpublish",
                                 "/api/equipment/*/reject",
                                 "/api/equipment/*/request-correction",
                                 "/api/equipment/*/reference").hasRole("ADMIN")

                // --- Demandes de devis : émises par le client, validées par VOLTA ---
                // Le fournisseur ne voit une demande qu'une fois transmise par
                // l'administration : ces deux gestes lui sont donc fermés.
                .requestMatchers("/api/quote-requests/*/approve",
                                 "/api/quote-requests/*/handle",
                                 "/api/quote-requests/*/close",
                                 "/api/quote-requests/*/reject").hasRole("ADMIN")
                // Ranger une demande est un geste de son auteur : le service
                // vérifie qu'il en est bien le propriétaire.
                .requestMatchers("/api/quote-requests/*/hidden").hasAnyRole("CLIENT", "ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/quote-requests").hasAnyRole("CLIENT", "ADMIN")

                // --- Devis : rédigés par le fournisseur, tranchés par le client ---
                .requestMatchers(HttpMethod.POST, "/api/quotes").hasAnyRole("SUPPLIER", "ADMIN")
                .requestMatchers("/api/quotes/*/accept", "/api/quotes/*/reject").hasAnyRole("CLIENT", "ADMIN")

                // --- Inspections : métier du technicien ---
                .requestMatchers(HttpMethod.POST, "/api/inspections").hasAnyRole("TECHNICAL", "ADMIN")
                .requestMatchers("/api/inspections/**").hasAnyRole("TECHNICAL", "ADMIN")

                // --- Anomalies : relevées par le technicien, traitées par le fournisseur ---
                .requestMatchers(HttpMethod.POST, "/api/anomalies").hasAnyRole("TECHNICAL", "ADMIN")
                .requestMatchers("/api/anomalies/*/transition").hasAnyRole("SUPPLIER", "ADMIN")

                // --- Réservations : le fournisseur répond, VOLTA qualifie et suit ---
                .requestMatchers("/api/rental-requests/*/accept",
                                 "/api/rental-requests/*/decline").hasAnyRole("SUPPLIER", "ADMIN")
                // Démarrer et clore appartiennent à qui exécute : le
                // fournisseur quand la demande lui a été transmise, VOLTA quand
                // elle s'en est chargée. Réservés à l'administration, ils
                // obligeaient un loueur présent sur le chantier à téléphoner
                // pour qu'on note à sa place que la machine était partie.
                // Le service vérifie que la réservation est bien la sienne.
                .requestMatchers("/api/rental-requests/*/start",
                                 "/api/rental-requests/*/complete").hasAnyRole("SUPPLIER", "ADMIN")
                .requestMatchers("/api/rental-requests/*/qualify",
                                 "/api/rental-requests/*/confirm",
                                 "/api/rental-requests/*/cancel").hasRole("ADMIN")

                // --- Volta Market : le vendeur rédige, l'équipe VOLTA publie ---
                .requestMatchers(HttpMethod.POST, "/api/market/listings").hasAnyRole("SUPPLIER", "ADMIN")
                .requestMatchers(HttpMethod.PUT, "/api/market/listings/*").hasAnyRole("SUPPLIER", "ADMIN")
                .requestMatchers("/api/market/listings/*/submit",
                                 "/api/market/listings/*/withdraw").hasAnyRole("SUPPLIER", "ADMIN")
                // Déclarer une non-livraison revient au vendeur concerné ;
                // l'administration peut le faire à sa place après un appel.
                .requestMatchers("/api/market/requests/*/delivery-failure").hasAnyRole("SUPPLIER", "ADMIN")
                // Répondre à une proposition est l'acte de l'acheteur ; le
                // service vérifie ensuite que la commande est bien la sienne.
                .requestMatchers(HttpMethod.POST, "/api/market/requests/*/response")
                    .hasAnyRole("CLIENT", "ADMIN")
                .requestMatchers("/api/market/listings/*/publish",
                                 "/api/market/listings/*/reject",
                                 "/api/market/listings/*/feature",
                                 "/api/market/listings/*/sold",
                                 "/api/market/requests/*/stage").hasRole("ADMIN")

                // --- Management commercial et journal d'audit : équipe VOLTA ---
                .requestMatchers("/api/opportunities/**").hasRole("ADMIN")
                .requestMatchers("/api/audit/**").hasRole("ADMIN")

                // --- Webhooks : configuration de la plateforme ---
                // Ils ne tombaient que sous « anyRequest().authenticated() » :
                // n'importe quel compte, y compris un client inscrit en deux
                // minutes, pouvait lister les abonnements, en supprimer, ou en
                // créer un vers sa propre adresse et recevoir chaque événement
                // du catalogue — le serveur appelant l'URL fournie.
                .requestMatchers("/api/webhooks", "/api/webhooks/**").hasRole("ADMIN")

                .anyRequest().authenticated()
            )

            // Le filtre précède l'authentification par formulaire : le contexte
            // doit être peuplé avant que les règles ci-dessus soient évaluées.
            .addFilterBefore(sessionAuthFilter, UsernamePasswordAuthenticationFilter.class)

            // Sans ces gestionnaires, Spring renvoie une page de connexion HTML
            // à un client qui attend du JSON.
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint((request, response, authEx) ->
                    writeError(response, 401, "Authentification requise"))
                .accessDeniedHandler((request, response, deniedEx) ->
                    writeError(response, 403, "Vous n'avez pas les droits nécessaires pour cette action"))
            );

        return http.build();
    }

    /**
     * Réponse d'erreur JSON, de même forme que celles du GlobalExceptionHandler.
     *
     * Le JSON est écrit à la main plutôt que par un ObjectMapper : ces
     * gestionnaires s'exécutent avant la couche de sérialisation de Spring MVC,
     * et le message est la seule valeur variable.
     */
    private void writeError(jakarta.servlet.http.HttpServletResponse response,
                            int status, String message) throws java.io.IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");

        String error = status == 401 ? "Unauthorized" : "Forbidden";
        // Les guillemets du message sont échappés : un message non échappé
        // produirait un JSON invalide.
        String safeMessage = message == null ? "" : message.replace("\\", "\\\\").replace("\"", "\\\"");

        response.getWriter().write(
                "{\"status\":" + status
                + ",\"error\":\"" + error + "\""
                + ",\"message\":\"" + safeMessage + "\"}");
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();

        // Les origines sont désormais énumérées : avec "*" et allowCredentials,
        // n'importe quel site pouvait appeler l'API avec les droits du visiteur.
        java.util.List<String> origines = new java.util.ArrayList<>(List.of(allowedOrigins.split(",")));
        // L'application Android et iOS (Capacitor) sert ses écrans depuis ces
        // deux origines fixes, internes au téléphone.
        origines.addAll(List.of("https://localhost", "capacitor://localhost"));
        configuration.setAllowedOrigins(origines);
        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(Arrays.asList("*"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", configuration);
        // Les pièces protégées se lisent avec la session, donc hors de <img>.
        source.registerCorsConfiguration("/uploads/**", configuration);
        return source;
    }
}
