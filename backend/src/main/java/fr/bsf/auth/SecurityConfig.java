package fr.bsf.auth;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import fr.bsf.auth.account.PasswordChangeService;
import fr.bsf.auth.api.ApiSecurityErrors;
import fr.bsf.auth.api.IssuedAfterPasswordChangeValidator;
import fr.bsf.auth.login.LoginFailureHandler;
import fr.bsf.auth.startup.PublicAddress;
import fr.bsf.auth.startup.SigningKeys;
import fr.bsf.auth.user.BsfUserDetailsService;
import fr.bsf.auth.user.JdbcUserDirectory;
import fr.bsf.auth.user.PasswordStore;
import fr.bsf.auth.user.UserDirectory;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.authentication.AccountStatusUserDetailsChecker;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.authorization.JdbcOAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.client.InMemoryRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Serveur d'autorisation OIDC de {@code bsf-auth}, aligné sur le contrat BSF-11
 * ({@code bsf-contracts/auth/openapi.yaml}). Issu du spike BSF-9.
 *
 * <ul>
 *   <li>clients publics + PKCE obligatoire, un client par produit, une adresse de retour par client (D-076) ;</li>
 *   <li>JWKS sur {@code /.well-known/jwks.json} (défaut du framework : {@code /oauth2/jwks}) ;</li>
 *   <li>jetons : {@code sub} = UUID, {@code email}, {@code roles} — voir {@link TokenClaimsCustomizer} ;</li>
 *   <li>comptes, mots de passe et autorisations dans PostgreSQL (BSF-53) ; clients dans le code (D-076).</li>
 * </ul>
 *
 * <p>Encore en mémoire : la clé de signature et la session de connexion (ADR-003).
 */
@Configuration
@EnableWebSecurity
@EnableScheduling
public class SecurityConfig {

    private static final Logger LOG = LoggerFactory.getLogger(SecurityConfig.class);

    /** Clients de développement (D-076). Les adresses de production viendront avec l'hébergement (ADR-006). */
    public static final String PORTAIL_CLIENT_ID = "portail-dev";

    public static final String PASSEPORT_CLIENT_ID = "passeport-dev";
    /**
     * Adresses de retour par défaut, en développement (D-076). Réglables par {@code BSF_PORTAIL_REDIRECT_URI}
     * et {@code BSF_PASSEPORT_REDIRECT_URI} (application.properties).
     */
    public static final String PORTAIL_REDIRECT_URI = "http://localhost:4200/callback";

    public static final String PASSEPORT_REDIRECT_URI = "http://localhost:4201/callback";
    /**
     * Durée du jeton d'accès (ADR-003). C'est aussi le délai pendant lequel un compte désactivé garde l'accès au
     * Portail et au Passeport : les API vérifient le jeton sans nous appeler (D-042).
     */
    public static final Duration ACCESS_TOKEN_LIFETIME = Duration.ofMinutes(30);

    public static final String JWKS_PATH = "/.well-known/jwks.json";

    /** Chaîne dédiée aux endpoints du protocole (authorize, token, jwks, discovery). */
    @Bean
    @Order(1)
    SecurityFilterChain authorizationServerSecurityFilterChain(HttpSecurity http) throws Exception {
        http.oauth2AuthorizationServer((authorizationServer) -> {
                    http.securityMatcher(authorizationServer.getEndpointsMatcher());
                    authorizationServer.oidc(Customizer.withDefaults());
                })
                // Les applications web appellent /oauth2/token et /.well-known/* depuis le navigateur.
                .cors(Customizer.withDefaults())
                .authorizeHttpRequests((authorize) -> authorize.anyRequest().authenticated())
                // Une requête HTML non authentifiée sur /oauth2/authorize part vers la page de connexion.
                .exceptionHandling((exceptions) -> exceptions.defaultAuthenticationEntryPointFor(
                        new LoginUrlAuthenticationEntryPoint("/login"),
                        new MediaTypeRequestMatcher(MediaType.TEXT_HTML)));
        return http.build();
    }

    /**
     * Chaîne des API de {@code bsf-auth} ({@code /api/**}) : jeton d'accès obligatoire, sans session ni cookie,
     * donc sans CSRF. Erreurs 401 et 403 au format commun. Un jeton émis avant le dernier changement de
     * mot de passe de son titulaire est refusé.
     */
    @Bean
    @Order(2)
    SecurityFilterChain apiSecurityFilterChain(HttpSecurity http, RSAKey rsaKey, PasswordStore passwords)
            throws Exception {
        NimbusJwtDecoder decoder =
                NimbusJwtDecoder.withPublicKey(rsaKey.toRSAPublicKey()).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefault(), new IssuedAfterPasswordChangeValidator(passwords)));
        ApiSecurityErrors errors = new ApiSecurityErrors();
        http.securityMatcher("/api/**")
                .cors(Customizer.withDefaults())
                .authorizeHttpRequests((authorize) -> authorize.anyRequest().authenticated())
                .sessionManagement((session) -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf((csrf) -> csrf.disable())
                .oauth2ResourceServer((resourceServer) -> resourceServer
                        .jwt((jwt) -> jwt.decoder(decoder))
                        .authenticationEntryPoint(errors)
                        .accessDeniedHandler(errors))
                .exceptionHandling((exceptions) ->
                        exceptions.authenticationEntryPoint(errors).accessDeniedHandler(errors));
        return http.build();
    }

    /** Chaîne par défaut : la page de connexion (formulaire) pour tout le reste. */
    @Bean
    @Order(3)
    SecurityFilterChain defaultSecurityFilterChain(HttpSecurity http) throws Exception {
        http.authorizeHttpRequests((authorize) -> authorize
                        // "/login" explicitement : le permitAll() de formLogin ne couvre pas /login?error ni
                        // /login?desactive.
                        .requestMatchers("/login", "/css/**", "/fonts/**", "/img/**", "/js/**", "/error")
                        .permitAll()
                        .anyRequest()
                        .authenticated())
                // Page de connexion de bsf-auth (D-040), maquette BSF-30 : templates/login.html.
                .formLogin((form) -> form.loginPage("/login")
                        .failureHandler(new LoginFailureHandler())
                        .permitAll());
        return http.build();
    }

    /**
     * Le mot de passe est vérifié <strong>avant</strong> l'état du compte. Par défaut, Spring Security refuse
     * un compte désactivé avant de regarder le mot de passe : la page « Accès impossible » révélerait alors
     * à n'importe qui qu'une adresse correspond à un compte désactivé. Ici, sans le bon mot de passe,
     * la réponse est la même que pour une adresse inconnue (BSF-10).
     */
    @Bean
    DaoAuthenticationProvider authenticationProvider(UserDetailsService userDetailsService, PasswordEncoder encoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(encoder);
        provider.setPreAuthenticationChecks((user) -> {});
        provider.setPostAuthenticationChecks(new AccountStatusUserDetailsChecker());
        return provider;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    /**
     * Origines des applications web autorisées à appeler bsf-auth depuis le navigateur (CORS) : en
     * développement, le Portail (4200) et le Passeport (4201) — D-076. Réglables par
     * {@code BSF_CORS_ALLOWED_ORIGINS} (application.properties), notamment en production (ADR-006). Aucun cookie n'est envoyé en CORS : les appels portent
     * le code PKCE ou le jeton d'accès, pas la session de bsf-auth.
     */
    @Bean
    CorsConfigurationSource corsConfigurationSource(@Value("${bsf.cors.allowed-origins}") List<String> origins) {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(origins);
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        cors.setAllowCredentials(false);
        cors.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/oauth2/token", cors);
        source.registerCorsConfiguration("/.well-known/**", cors);
        source.registerCorsConfiguration("/userinfo", cors);
        source.registerCorsConfiguration("/api/**", cors);
        return source;
    }

    @Bean
    UserDirectory userDirectory(JdbcClient jdbc) {
        return new JdbcUserDirectory(jdbc);
    }

    /** Mots de passe hachés, dans la base. */
    @Bean
    PasswordStore passwordStore(JdbcClient jdbc) {
        return new PasswordStore(jdbc);
    }

    /**
     * Codes et jetons émis, dans la base : un code reste échangeable après un redémarrage, et un code déjà
     * utilisé reste refusé. Pas de service de consentement : aucun client n'en demande.
     */
    @Bean
    OAuth2AuthorizationService authorizationService(JdbcOperations jdbc, RegisteredClientRepository clients) {
        return new JdbcOAuth2AuthorizationService(jdbc, clients);
    }

    @Bean
    ExpiredAuthorizationsPurge expiredAuthorizationsPurge(JdbcClient jdbc) {
        return new ExpiredAuthorizationsPurge(jdbc);
    }

    @Bean
    UserDetailsService userDetailsService(UserDirectory directory, PasswordStore passwords) {
        return new BsfUserDetailsService(directory, passwords);
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    PasswordChangeService passwordChangeService(
            UserDirectory directory, PasswordStore passwords, PasswordEncoder encoder, Clock clock) {
        return new PasswordChangeService(directory, passwords, encoder, clock);
    }

    /** Le Portail et le Passeport, clients publics (applications web) : pas de secret, PKCE obligatoire. */
    @Bean
    RegisteredClientRepository registeredClientRepository(
            @Value("${bsf.clients.portail.redirect-uri}") String portailRedirectUri,
            @Value("${bsf.clients.passeport.redirect-uri}") String passeportRedirectUri,
            @Value("${bsf.clients.portail.post-logout-uri}") String portailPostLogoutUri,
            @Value("${bsf.clients.passeport.post-logout-uri}") String passeportPostLogoutUri,
            @Value("${bsf.cors.allowed-origins}") List<String> corsOrigins) {
        for (String uri : List.of(portailRedirectUri, passeportRedirectUri)) {
            String origin = originOf(uri);
            if (!corsOrigins.contains(origin)) {
                LOG.warn(
                        "L'adresse de retour {} n'a pas son origine {} dans BSF_CORS_ALLOWED_ORIGINS : "
                                + "l'application ne pourra pas joindre bsf-auth depuis le navigateur.",
                        uri,
                        origin);
            }
        }
        return new InMemoryRegisteredClientRepository(
                publicClient(PORTAIL_CLIENT_ID, "Portail B-School Factory", portailRedirectUri, portailPostLogoutUri),
                publicClient(PASSEPORT_CLIENT_ID, "Passeport digital", passeportRedirectUri, passeportPostLogoutUri));
    }

    /** Origine d'une adresse (schéma, hôte, port), telle que le navigateur l'envoie dans l'en-tête Origin. */
    static String originOf(String uri) {
        URI parsed = URI.create(uri);
        return parsed.getScheme() + "://" + parsed.getHost() + (parsed.getPort() == -1 ? "" : ":" + parsed.getPort());
    }

    /** @param clientName nom affiché sur la page de connexion (« redirigé depuis le … ») */
    private static RegisteredClient publicClient(
            String clientId, String clientName, String redirectUri, String postLogoutUri) {
        // Identifiant stable : les autorisations en base y font référence, il doit survivre à un redémarrage.
        return RegisteredClient.withId(clientId)
                .clientId(clientId)
                .clientName(clientName)
                .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri(redirectUri)
                .postLogoutRedirectUri(postLogoutUri)
                .scope(OidcScopes.OPENID)
                .scope(OidcScopes.PROFILE)
                .scope(OidcScopes.EMAIL)
                .clientSettings(ClientSettings.builder()
                        .requireProofKey(true)
                        .requireAuthorizationConsent(false)
                        .build())
                .tokenSettings(TokenSettings.builder()
                        .accessTokenTimeToLive(ACCESS_TOKEN_LIFETIME)
                        .build())
                .build();
    }

    /** Clé de signature (ADR-003) : un fichier hors du dépôt, ou une clé temporaire en développement. */
    @Bean
    RSAKey rsaKey(@Value("${bsf.signing-key.path}") String path, @Value("${bsf.dev.password}") String devPassword) {
        return SigningKeys.load(path, !devPassword.isBlank());
    }

    @Bean
    JWKSource<SecurityContext> jwkSource(RSAKey rsaKey) {
        return new ImmutableJWKSet<>(new JWKSet(rsaKey));
    }

    /** Décodeur interne au serveur (userinfo, etc.), basé sur la clé publique. */
    @Bean
    JwtDecoder jwtDecoder(RSAKey rsaKey) throws JOSEException {
        return NimbusJwtDecoder.withPublicKey(rsaKey.toRSAPublicKey()).build();
    }

    /** L'émetteur des jetons est l'adresse publique si elle est donnée, sinon l'adresse de la requête (sur un poste). */
    @Bean
    AuthorizationServerSettings authorizationServerSettings(@Value("${bsf.public-url}") String publicUrl) {
        AuthorizationServerSettings.Builder settings =
                AuthorizationServerSettings.builder().jwkSetEndpoint(JWKS_PATH);
        String issuer = PublicAddress.check(publicUrl);
        return (issuer == null ? settings : settings.issuer(issuer)).build();
    }

    @Bean
    OAuth2TokenCustomizer<JwtEncodingContext> tokenClaimsCustomizer(UserDirectory directory) {
        return new TokenClaimsCustomizer(directory);
    }
}
