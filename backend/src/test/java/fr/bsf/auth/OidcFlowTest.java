package fr.bsf.auth;

import static fr.bsf.auth.SecurityConfig.JWKS_PATH;
import static fr.bsf.auth.SecurityConfig.PASSEPORT_CLIENT_ID;
import static fr.bsf.auth.SecurityConfig.PASSEPORT_REDIRECT_URI;
import static fr.bsf.auth.SecurityConfig.PORTAIL_CLIENT_ID;
import static fr.bsf.auth.SecurityConfig.PORTAIL_REDIRECT_URI;
import static fr.bsf.auth.startup.DevAccounts.ALICE;
import static fr.bsf.auth.startup.DevAccounts.DAVID;
import static fr.bsf.auth.startup.DevAccounts.FANNY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.jwk.JWKSet;
import fr.bsf.auth.db.TestPostgres;
import jakarta.servlet.ServletContext;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.interfaces.RSAPublicKey;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * Flux OIDC de bout en bout et forme des jetons promise par le contrat BSF-11
 * ({@code bsf-contracts/auth/openapi.yaml}). Issu du spike BSF-9.
 *
 * <p>Le test joue le rôle du navigateur, du Portail et du Passeport : il suit les redirections à la main,
 * se connecte avec le formulaire, échange le code (PKCE) contre les jetons, puis les vérifie comme le
 * ferait un autre produit. Le serveur démarre sur un port aléatoire avec un mot de passe aléatoire :
 * rien de secret n'est versionné. Il utilise une base PostgreSQL neuve, et ni le .env ni la base du poste.
 */
class OidcFlowTest {

    private static final String ALICE_EMAIL = "alice.martin@exemple.test";
    private static final String BRUNO_EMAIL_DESACTIVE = "bruno.petit@exemple.test";
    private static final String HUGO_EMAIL = "hugo.nguyen@exemple.test";
    private static final String CLAIRE_EMAIL = "claire.durand@exemple.test";
    private static final String PASSWORD_PATH = "/api/v1/me/password";
    private static final Pattern UUID_V4 =
            Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}");

    private static final String PASSWORD = UUID.randomUUID().toString();
    private static final Pattern CSRF = Pattern.compile("<input[^>]*name=\"_csrf\"[^>]*value=\"([^\"]+)\"");

    private static TestPostgres.Database db;
    private static ConfigurableApplicationContext context;
    private static String base;

    @BeforeAll
    static void startServer() throws Exception {
        db = TestPostgres.newDatabase();
        context = new SpringApplication(BsfAuthApplication.class)
                .run(db.applicationArguments("--bsf.dev.password=" + PASSWORD));
        base = "http://127.0.0.1:" + context.getEnvironment().getProperty("local.server.port");
    }

    @AfterAll
    static void stopServer() throws Exception {
        if (context != null) {
            context.close();
        }
        if (db != null) {
            db.close();
        }
    }

    // ------------------------------------------------------------------ le critère de sortie

    @Test
    void connexionParRedirectionPuisJetonValideAvecLaClePubliqueJwks() throws Exception {
        Pkce pkce = Pkce.generate();
        String state = UUID.randomUUID().toString();
        HttpClient browser = newBrowser();

        // 1. Le Portail redirige vers /oauth2/authorize ; l'utilisateur se connecte ; retour avec un code.
        String redirect = authorizeAndLogin(browser, authorizeUrl(pkce.challenge(), state));
        assertThat(redirect).startsWith(PORTAIL_REDIRECT_URI);
        assertThat(queryParam(redirect, "state")).isEqualTo(state);
        String code = queryParam(redirect, "code");
        assertThat(code).isNotBlank();

        // 2. Échange du code contre les jetons (PKCE, client public, sans secret).
        HttpResponse<String> tokens = exchange(code, pkce.verifier());
        assertThat(tokens.statusCode()).as(tokens.body()).isEqualTo(200);
        String accessToken = jsonString(tokens.body(), "access_token");
        String idToken = jsonString(tokens.body(), "id_token");

        // 3a. Validation par un décodeur qui va chercher la clé sur l'endpoint JWKS.
        NimbusJwtDecoder viaJwks =
                NimbusJwtDecoder.withJwkSetUri(base + JWKS_PATH).build();
        viaJwks.setJwtValidator(JwtValidators.createDefaultWithIssuer(base));
        Jwt jwt = viaJwks.decode(accessToken);

        assertThat(jwt.getIssuer().toString()).isEqualTo(base);
        assertThat(jwt.getAudience()).contains(PORTAIL_CLIENT_ID);
        assertThat(jwt.getExpiresAt()).isAfter(Instant.now());
        assertThat(viaJwks.decode(idToken).getAudience()).contains(PORTAIL_CLIENT_ID);

        // 3b. Validation « hors ligne » : décodeur construit avec la seule clé publique, sans rappeler le serveur.
        //     C'est ce que feront le Référentiel et le Passeport (D-019, point de panne unique évité).
        JWKSet published = JWKSet.parse(get(newBrowser(), base + JWKS_PATH).body());
        assertThat(published.getKeys()).hasSize(1);
        assertThat(published.getKeys().get(0).isPrivate())
                .as("la clé privée ne doit jamais être publiée")
                .isFalse();
        RSAPublicKey publicKey = published.getKeys().get(0).toRSAKey().toRSAPublicKey();
        JwtDecoder offline = NimbusJwtDecoder.withPublicKey(publicKey).build();
        assertThat(offline.decode(accessToken).getSubject()).isEqualTo(ALICE.toString());
    }

    // ------------------------------------------------------------------ la forme du jeton (contrat BSF-11)

    @Test
    void leJetonDAccesPorteUuidEmailEtRolesSansPrefixe() throws Exception {
        Jwt jwt = decodeViaJwks(
                tokensFor(ALICE_EMAIL, PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI).access());

        assertThat(jwt.getSubject())
                .as("sub = UUID v4 (RG-23), jamais l'adresse de connexion")
                .isEqualTo(ALICE.toString())
                .matches(UUID_V4);
        assertThat(jwt.getClaimAsString("email")).isEqualTo(ALICE_EMAIL);
        assertThat(jwt.getClaimAsStringList("roles")).containsExactly("ALTERNANT");
    }

    @Test
    void lIdTokenPorteAussiUuidEmailEtRoles() throws Exception {
        // D-043 : les rôles figurent aussi dans l'id_token, pour l'affichage côté navigateur.
        Jwt idToken = decodeViaJwks(
                tokensFor(ALICE_EMAIL, PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI).id());

        assertThat(idToken.getSubject()).isEqualTo(ALICE.toString());
        assertThat(idToken.getClaimAsString("email")).isEqualTo(ALICE_EMAIL);
        assertThat(idToken.getClaimAsStringList("roles")).containsExactly("ALTERNANT");
        // Portée « profile » : prénom et nom pour l'affichage ; jamais dans le jeton d'accès.
        assertThat(idToken.getClaimAsString("given_name")).isEqualTo("Alice");
        assertThat(idToken.getClaimAsString("family_name")).isEqualTo("Martin");
        Jwt access = decodeViaJwks(
                tokensFor(ALICE_EMAIL, PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI).access());
        assertThat(access.getClaims()).doesNotContainKeys("given_name", "family_name");
    }

    @Test
    void unUtilisateurAPlusieursRolesLesRetrouveTous() throws Exception {
        Jwt jwt = decodeViaJwks(tokensFor("fanny.moreau@exemple.test", PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI)
                .access());
        assertThat(jwt.getSubject()).isEqualTo(FANNY.toString());
        assertThat(jwt.getClaimAsStringList("roles"))
                .containsExactlyInAnyOrder("RESPONSABLE_PEDAGOGIQUE", "PORTEUR")
                .noneMatch((role) -> role.startsWith("ROLE_"));
    }

    @Test
    void unAutreProduitVerifieLeJetonSansVerifierLAudience() throws Exception {
        // D-042 : le Passeport accepte un jeton émis pour le Portail. Il vérifie signature, émetteur, expiration.
        String forPortail =
                tokensFor(ALICE_EMAIL, PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI).access();
        NimbusJwtDecoder passeport =
                NimbusJwtDecoder.withJwkSetUri(base + JWKS_PATH).build();
        passeport.setJwtValidator(JwtValidators.createDefaultWithIssuer(base));

        Jwt jwt = passeport.decode(forPortail);
        assertThat(jwt.getAudience()).doesNotContain(PASSEPORT_CLIENT_ID);
        assertThat(jwt.getClaimAsStringList("roles")).containsExactly("ALTERNANT");
    }

    @Test
    void unJetonExpireEstRefuseParUnAutreProduit() throws Exception {
        String accessToken =
                tokensFor(ALICE_EMAIL, PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI).access();
        // On avance l'horloge du vérificateur d'un jour : le jeton est alors expiré.
        JwtTimestampValidator tomorrow = new JwtTimestampValidator(Duration.ZERO);
        tomorrow.setClock(Clock.offset(Clock.systemUTC(), Duration.ofDays(1)));
        NimbusJwtDecoder verifier =
                NimbusJwtDecoder.withJwkSetUri(base + JWKS_PATH).build();
        verifier.setJwtValidator(tomorrow);

        assertThatThrownBy(() -> verifier.decode(accessToken)).isInstanceOf(JwtException.class);
    }

    @Test
    void unJetonDUnAutreEmetteurEstRefuse() throws Exception {
        String accessToken =
                tokensFor(ALICE_EMAIL, PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI).access();
        NimbusJwtDecoder verifier =
                NimbusJwtDecoder.withJwkSetUri(base + JWKS_PATH).build();
        verifier.setJwtValidator(JwtValidators.createDefaultWithIssuer("http://autre-emetteur.exemple.test"));

        assertThatThrownBy(() -> verifier.decode(accessToken)).isInstanceOf(JwtException.class);
    }

    @Test
    void unCompteDesactiveAvecLeBonMotDePasseVoitAccesImpossibleSansJeton() throws Exception {
        HttpClient browser = newBrowser();
        String afterLogin = submitLogin(
                browser,
                authorizeUrl(
                        PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI, Pkce.generate().challenge(), "s"),
                BRUNO_EMAIL_DESACTIVE);
        assertThat(afterLogin).endsWith("/login?desactive").doesNotContain("code=");
        String page = get(browser, resolve(afterLogin).toString()).body();
        assertThat(page).contains("<h1>Accès impossible</h1>", "contactez un administrateur", "Retour à la connexion");
    }

    @Test
    void unCompteDesactiveAvecUnMauvaisMotDePasseNeSeDistinguePasDUnCompteInconnu() throws Exception {
        // Le mot de passe est vérifié avant l'état du compte : sans lui, rien ne révèle qu'un compte existe.
        String authorize = authorizeUrl(
                PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI, Pkce.generate().challenge(), "s");
        String disabledWrongPassword =
                submitLogin(newBrowser(), authorize, BRUNO_EMAIL_DESACTIVE, "pas-le-bon-mot-de-passe");
        String unknown = submitLogin(newBrowser(), authorize, "personne@exemple.test", "pas-le-bon-mot-de-passe");
        String knownWrongPassword = submitLogin(newBrowser(), authorize, ALICE_EMAIL, "pas-le-bon-mot-de-passe");
        assertThat(disabledWrongPassword).endsWith("/login?error");
        assertThat(unknown).isEqualTo(disabledWrongPassword);
        assertThat(knownWrongPassword).isEqualTo(disabledWrongPassword);
    }

    // ------------------------------------------------------------------ CORS : appels depuis le navigateur

    @Test
    void lesApplicationsDeclareesPeuventAppelerLeJetonDepuisLeNavigateur() throws Exception {
        for (String origin : new String[] {"http://localhost:4200", "http://localhost:4201"}) {
            HttpResponse<String> preflight = preflight(base + "/oauth2/token", origin, "POST");
            assertThat(preflight.statusCode()).as(origin).isEqualTo(200);
            assertThat(preflight.headers().firstValue("Access-Control-Allow-Origin"))
                    .hasValue(origin);
            assertThat(preflight.headers().firstValue("Access-Control-Allow-Credentials"))
                    .isEmpty();
        }
        HttpResponse<String> jwks = newBrowser()
                .send(
                        HttpRequest.newBuilder(URI.create(base + JWKS_PATH))
                                .header("Origin", "http://localhost:4201")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        assertThat(jwks.headers().firstValue("Access-Control-Allow-Origin")).hasValue("http://localhost:4201");
    }

    @Test
    void uneOrigineInconnueEstRefusee() throws Exception {
        HttpResponse<String> preflight = preflight(base + "/oauth2/token", "http://site-inconnu.exemple.test", "POST");
        assertThat(preflight.statusCode()).isEqualTo(403);
        assertThat(preflight.headers().firstValue("Access-Control-Allow-Origin"))
                .isEmpty();
    }

    private static HttpResponse<String> preflight(String url, String origin, String method) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .header("Origin", origin)
                .header("Access-Control-Request-Method", method)
                .header("Access-Control-Request-Headers", "content-type")
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .build();
        return newBrowser().send(request, HttpResponse.BodyHandlers.ofString());
    }

    // ------------------------------------------------------------------ la page de connexion (BSF-30)

    @Test
    void laPageDeConnexionSuitLaMaquette() throws Exception {
        HttpResponse<String> response = get(newBrowser(), base + "/login");
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body())
                .contains(
                        "<html lang=\"fr\"",
                        "<h1>Connexion</h1>",
                        "B-School Factory",
                        "<label for=\"username\">Adresse e-mail</label>",
                        "<label for=\"password\">Mot de passe</label>",
                        "autocomplete=\"current-password\"",
                        "Se connecter",
                        "/css/bsf-auth.css")
                .doesNotContain("Please sign in", "role=\"alert\"");
    }

    @Test
    void leLienMotDePasseOublieEstAfficheMaisInactif() throws Exception {
        String page = get(newBrowser(), base + "/login").body();
        Matcher link =
                Pattern.compile("<a[^>]*id=\"lien-mot-de-passe-oublie\"[^>]*>").matcher(page);
        assertThat(link.find()).as("lien présent, comme dans la maquette").isTrue();
        assertThat(link.group()).contains("aria-disabled=\"true\"").doesNotContain("href");
        assertThat(page).contains("Mot de passe oublié ?");
    }

    @Test
    void lesRessourcesDeLaPageSontPubliques() throws Exception {
        for (String path : new String[] {
            "/css/bsf-auth.css",
            "/img/logo-symbole.svg",
            "/js/connexion.js",
            "/fonts/noto-sans-latin-400-normal.woff2",
            "/fonts/barlow-latin-600-normal.woff2"
        }) {
            assertThat(get(newBrowser(), base + path).statusCode()).as(path).isEqualTo(200);
        }
    }

    @Test
    void apresUnEchecLeMessageEstNeutreEtLAdresseResteSaisie() throws Exception {
        HttpClient browser = newBrowser();
        String authorize = authorizeUrl(
                PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI, Pkce.generate().challenge(), "s");
        String afterLogin = submitLogin(browser, authorize, ALICE_EMAIL, "pas-le-bon-mot-de-passe");
        String page = get(browser, resolve(afterLogin).toString()).body();
        assertThat(page)
                .contains(
                        "role=\"alert\"",
                        "Adresse e-mail ou mot de passe incorrect. Vérifiez votre saisie et réessayez.",
                        "value=\"" + ALICE_EMAIL + "\"",
                        "aria-describedby=\"erreur-connexion\"");
    }

    @Test
    void lAdresseReafficheeEstEchappee() throws Exception {
        HttpClient browser = newBrowser();
        String authorize = authorizeUrl(
                PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI, Pkce.generate().challenge(), "s");
        String afterLogin = submitLogin(browser, authorize, "\"><script>alert(1)</script>", "x");
        String page = get(browser, resolve(afterLogin).toString()).body();
        assertThat(page).doesNotContain("<script>alert(1)</script>").contains("&lt;script&gt;");
    }

    @Test
    void apresUnEchecPuisUneReussiteLUtilisateurRevientBienAuProduit() throws Exception {
        HttpClient browser = newBrowser();
        Pkce pkce = Pkce.generate();
        String authorize = authorizeUrl(PASSEPORT_CLIENT_ID, PASSEPORT_REDIRECT_URI, pkce.challenge(), "reprise");
        String failed = submitLogin(browser, authorize, ALICE_EMAIL, "pas-le-bon-mot-de-passe");
        get(browser, resolve(failed).toString()); // l'utilisateur voit la page d'erreur

        // Second essai, depuis le formulaire de la page d'erreur : le flux OIDC reprend.
        String page = get(browser, base + "/login").body();
        Matcher csrf = CSRF.matcher(page);
        assertThat(csrf.find()).isTrue();
        String afterLogin = location(post(
                browser,
                base + "/login",
                "username=" + enc(ALICE_EMAIL) + "&password=" + enc(PASSWORD) + "&_csrf=" + enc(csrf.group(1))));
        String redirect = location(get(browser, resolve(afterLogin).toString()));
        assertThat(redirect).startsWith(PASSEPORT_REDIRECT_URI).contains("code=");
        assertThat(queryParam(redirect, "state")).isEqualTo("reprise");
    }

    @Test
    void enArrivantDuPasseportLaPageDitDOuVientLUtilisateur() throws Exception {
        HttpClient browser = newBrowser();
        String loginPage = location(get(
                browser,
                authorizeUrl(
                        PASSEPORT_CLIENT_ID,
                        PASSEPORT_REDIRECT_URI,
                        Pkce.generate().challenge(),
                        "s")));
        String page = get(browser, resolve(loginPage).toString()).body();
        assertThat(page).contains("Vous avez été redirigé depuis le Passeport digital.");
        // Sans flux OIDC en cours, pas d'encadré.
        assertThat(get(newBrowser(), base + "/login").body()).doesNotContain("Vous avez été redirigé");
    }

    // ------------------------------------------------------------------ changer son mot de passe (BSF-10)

    @Test
    void sansJetonLeChangementDeMotDePasseRenvoie401AuFormatCommun() throws Exception {
        HttpResponse<String> response = put(null, "{\"currentPassword\":\"x\",\"newPassword\":\"y\"}");
        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.headers().firstValue("Content-Type").orElse("")).startsWith("application/json");
        assertThat(response.body())
                .contains(
                        "\"code\":\"NON_AUTHENTIFIE\"",
                        "\"path\":\"" + PASSWORD_PATH + "\"",
                        "\"status\":401",
                        "\"timestamp\"");
    }

    @Test
    void unJetonFalsifieEstRefuseParLApi() throws Exception {
        String token =
                tokensFor(CLAIRE_EMAIL, PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI).access();
        String tampered = token.substring(0, token.length() - 4) + (token.endsWith("AAAA") ? "BBBB" : "AAAA");
        assertThat(put(tampered, body(PASSWORD, "un-nouveau-mot-de-passe")).statusCode())
                .isEqualTo(401);
    }

    @Test
    void unAncienMotDePasseFauxEstRefuseEtRienNeChange() throws Exception {
        String token =
                tokensFor(CLAIRE_EMAIL, PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI).access();
        HttpResponse<String> response = put(token, body("pas-le-bon-mot-de-passe", "un-nouveau-mot-de-passe"));
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("\"code\":\"MOT_DE_PASSE_INCORRECT\"");
        // Le mot de passe d'origine fonctionne toujours.
        assertThat(tokensFor(CLAIRE_EMAIL, PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI)
                        .access())
                .isNotBlank();
    }

    @Test
    void unNouveauMotDePasseTropCourtOuIdentiqueEstRefuse() throws Exception {
        String token =
                tokensFor(CLAIRE_EMAIL, PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI).access();
        HttpResponse<String> tooShort = put(token, body(PASSWORD, "court"));
        assertThat(tooShort.statusCode()).isEqualTo(400);
        assertThat(tooShort.body()).contains("\"code\":\"MOT_DE_PASSE_NON_CONFORME\"");
        HttpResponse<String> same = put(token, body(PASSWORD, PASSWORD));
        assertThat(same.statusCode()).isEqualTo(400);
        assertThat(same.body()).contains("\"code\":\"MOT_DE_PASSE_NON_CONFORME\"");
    }

    @Test
    void unCorpsIllisibleRenvoie400() throws Exception {
        String token =
                tokensFor(CLAIRE_EMAIL, PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI).access();
        HttpResponse<String> response = put(token, "{pas du json");
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("\"code\":\"REQUETE_INVALIDE\"");
    }

    @Test
    void apresUnChangementReussiSeulLeNouveauMotDePasseEtLesNouveauxJetonsFonctionnent() throws Exception {
        String newPassword = "nouveau-" + UUID.randomUUID();
        String oldToken =
                tokensFor(HUGO_EMAIL, PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI).access();
        Thread.sleep(1_100); // iat est à la seconde : le changement doit tomber dans une seconde postérieure

        assertThat(put(oldToken, body(PASSWORD, newPassword)).statusCode()).isEqualTo(204);

        // 1. Le jeton émis avant le changement est refusé par l'API de bsf-auth.
        assertThat(put(oldToken, body(newPassword, "encore-un-autre-mot-de-passe"))
                        .statusCode())
                .isEqualTo(401);
        // 2. L'ancien mot de passe ne permet plus de se connecter.
        String refused = submitLogin(
                newBrowser(),
                authorizeUrl(
                        PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI, Pkce.generate().challenge(), "s"),
                HUGO_EMAIL,
                PASSWORD);
        assertThat(refused).contains("/login?error");
        // 3. Le nouveau mot de passe fonctionne, et le jeton obtenu est accepté par l'API.
        String newToken = tokensFor(HUGO_EMAIL, newPassword, PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI)
                .access();
        HttpResponse<String> accepted = put(newToken, body("pas-le-bon-mot-de-passe", "encore-un-autre-mot-de-passe"));
        assertThat(accepted.statusCode())
                .as("un 400 prouve que le jeton a été accepté")
                .isEqualTo(400);
    }

    // ------------------------------------------------------------------ le SSO, raison d'être de D-019

    @Test
    void unSecondProduitObtientSonTicketSansRedemanderLeMotDePasse() throws Exception {
        HttpClient browser = newBrowser();

        // 1. Connexion complète sur le Portail : le navigateur repart avec le cookie de session de bsf-auth.
        Pkce portail = Pkce.generate();
        String first = authorizeAndLogin(
                browser, authorizeUrl(PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI, portail.challenge(), "p"));
        assertThat(first).startsWith(PORTAIL_REDIRECT_URI);

        // 2. Le même navigateur va sur le Passeport : UNE seule requête, et retour direct avec un code.
        //    Aucun passage par /login : c'est le SSO.
        Pkce passeport = Pkce.generate();
        String second = location(
                get(browser, authorizeUrl(PASSEPORT_CLIENT_ID, PASSEPORT_REDIRECT_URI, passeport.challenge(), "r")));
        assertThat(second)
                .as("le Passeport ne doit pas redemander le mot de passe")
                .startsWith(PASSEPORT_REDIRECT_URI)
                .doesNotContain("/login");
        assertThat(queryParam(second, "state")).isEqualTo("r");

        // 3. Le Passeport échange son code et reçoit un jeton émis pour lui, pour le même utilisateur.
        HttpResponse<String> tokens =
                exchange(PASSEPORT_CLIENT_ID, PASSEPORT_REDIRECT_URI, queryParam(second, "code"), passeport.verifier());
        assertThat(tokens.statusCode()).as(tokens.body()).isEqualTo(200);
        Jwt jwt = decodeViaJwks(jsonString(tokens.body(), "access_token"));
        assertThat(jwt.getSubject()).isEqualTo(ALICE.toString());
        assertThat(jwt.getAudience()).contains(PASSEPORT_CLIENT_ID).doesNotContain(PORTAIL_CLIENT_ID);
    }

    @Test
    void sansSessionLeSecondProduitPasseParLaConnexion() throws Exception {
        // Témoin du test précédent : un navigateur neuf, sans cookie, est bien renvoyé vers /login.
        String location = location(get(
                newBrowser(),
                authorizeUrl(
                        PASSEPORT_CLIENT_ID,
                        PASSEPORT_REDIRECT_URI,
                        Pkce.generate().challenge(),
                        "r")));
        assertThat(resolve(location).getPath()).isEqualTo("/login");
    }

    // ------------------------------------------------------------------ ce qui doit être refusé

    @Test
    void unVerifierPkceIncorrectEstRefuse() throws Exception {
        Pkce pkce = Pkce.generate();
        String redirect = authorizeAndLogin(newBrowser(), authorizeUrl(pkce.challenge(), "s"));
        HttpResponse<String> response =
                exchange(queryParam(redirect, "code"), Pkce.generate().verifier());
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("invalid_grant");
    }

    @Test
    void unCodeNeServQuUneFois() throws Exception {
        Pkce pkce = Pkce.generate();
        String code = queryParam(authorizeAndLogin(newBrowser(), authorizeUrl(pkce.challenge(), "s")), "code");
        assertThat(exchange(code, pkce.verifier()).statusCode()).isEqualTo(200);
        assertThat(exchange(code, pkce.verifier()).statusCode()).isEqualTo(400);
    }

    @Test
    void sansPkceLaDemandeEstRefusee() throws Exception {
        String redirect = authorizeAndLogin(newBrowser(), authorizeUrl(null, "s"));
        assertThat(redirect).startsWith(PORTAIL_REDIRECT_URI).contains("error=invalid_request");
    }

    @Test
    void unJetonFalsifieEstRefuse() throws Exception {
        Pkce pkce = Pkce.generate();
        String code = queryParam(authorizeAndLogin(newBrowser(), authorizeUrl(pkce.challenge(), "s")), "code");
        String accessToken = jsonString(exchange(code, pkce.verifier()).body(), "access_token");

        String[] parts = accessToken.split("\\.");
        int middle = parts[2].length() / 2;
        char original = parts[2].charAt(middle);
        String altered = parts[2].substring(0, middle) + (original == 'A' ? 'B' : 'A') + parts[2].substring(middle + 1);
        String tampered = parts[0] + "." + parts[1] + "." + altered;

        NimbusJwtDecoder viaJwks =
                NimbusJwtDecoder.withJwkSetUri(base + JWKS_PATH).build();
        assertThatThrownBy(() -> viaJwks.decode(tampered)).isInstanceOf(JwtException.class);
    }

    @Test
    void laDecouverteAnnonceLeBonEndpointJwks() throws Exception {
        String discovery =
                get(newBrowser(), base + "/.well-known/openid-configuration").body();
        assertThat(discovery).contains("\"jwks_uri\":\"" + base + JWKS_PATH + "\"");
    }

    // ------------------------------------------------------------------ ce qui vit dans la base (BSF-53)

    @Test
    void lAutorisationEnBaseDesigneLeCompteParSonUuidEtSansMotDePasse() throws Exception {
        tokensFor(ALICE_EMAIL, PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI);
        JdbcClient jdbc = context.getBean(JdbcClient.class);
        assertThat(jdbc.sql("SELECT DISTINCT registered_client_id FROM oauth2_authorization")
                        .query(String.class)
                        .list())
                .isSubsetOf(PORTAIL_CLIENT_ID, PASSEPORT_CLIENT_ID);
        assertThat(jdbc.sql("SELECT count(*) FROM oauth2_authorization WHERE principal_name = :alice")
                        .param("alice", ALICE.toString())
                        .query(Long.class)
                        .single())
                .isPositive();
        String hash = jdbc.sql("SELECT password_hash FROM app_user WHERE id = :alice")
                .param("alice", ALICE)
                .query(String.class)
                .single();
        assertThat(jdbc.sql("SELECT attributes FROM oauth2_authorization")
                        .query(String.class)
                        .list())
                .isNotEmpty()
                .noneMatch((attributes) ->
                        attributes.contains(hash) || attributes.contains("{bcrypt}") || attributes.contains(PASSWORD));
    }

    @Test
    void unCodeEmisAvantUnRedemarrageResteEchangeableUneSeuleFois() throws Exception {
        Pkce pkce = Pkce.generate();
        String code = queryParam(authorizeAndLogin(newBrowser(), authorizeUrl(pkce.challenge(), "s")), "code");
        // Un second service sur la même base : c'est ce que voit un code émis juste avant un redémarrage.
        try (ConfigurableApplicationContext restarted = new SpringApplication(BsfAuthApplication.class)
                .run(db.applicationArguments("--bsf.dev.password=" + PASSWORD))) {
            String url =
                    "http://127.0.0.1:" + restarted.getEnvironment().getProperty("local.server.port") + "/oauth2/token";
            String form =
                    "grant_type=authorization_code&code=" + enc(code) + "&redirect_uri=" + enc(PORTAIL_REDIRECT_URI)
                            + "&client_id=" + PORTAIL_CLIENT_ID + "&code_verifier=" + enc(pkce.verifier());
            HttpResponse<String> tokens = post(newBrowser(), url, form);
            assertThat(tokens.statusCode()).as(tokens.body()).isEqualTo(200);
        }
        assertThat(exchange(code, pkce.verifier()).statusCode())
                .as("déjà échangé auprès de l'autre")
                .isEqualTo(400);
    }

    @Test
    void unCompteDesactiveApresSaConnexionNObtientPlusDeJeton() throws Exception {
        HttpClient browser = newBrowser();
        authorizeAndLogin(browser, authorizeUrl(Pkce.generate().challenge(), "s"), "david.leroy@exemple.test");
        JdbcClient jdbc = context.getBean(JdbcClient.class);
        jdbc.sql("UPDATE app_user SET status = 'DESACTIVE', deactivated_at = now() WHERE id = :id")
                .param("id", DAVID)
                .update();

        // Sa session est encore ouverte : il reçoit un code, mais l'échange est refusé.
        Pkce pkce = Pkce.generate();
        String code = queryParam(location(get(browser, authorizeUrl(pkce.challenge(), "s"))), "code");
        HttpResponse<String> response = exchange(code, pkce.verifier());
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("invalid_grant").doesNotContain("access_token");
    }

    @Test
    void leJetonEnBaseEstReluParUserinfo() throws Exception {
        String token =
                tokensFor(ALICE_EMAIL, PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI).access();
        HttpResponse<String> response = newBrowser()
                .send(
                        HttpRequest.newBuilder(URI.create(base + "/userinfo"))
                                .header("Authorization", "Bearer " + token)
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(response.body()).contains("\"sub\":\"" + ALICE + "\"").doesNotContain("password");
    }

    @Test
    void lAdresseDeConnexionIgnoreLaCasse() throws Exception {
        assertThat(decodeViaJwks(tokensFor("Alice.MARTIN@Exemple.Test", PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI)
                                .access())
                        .getSubject())
                .isEqualTo(ALICE.toString());
    }

    // ------------------------------------------------------------------ durées et déconnexion (ADR-003)

    @Test
    void leJetonDure30MinutesPourLesDeuxProduitsEtSansJetonDeRenouvellement() throws Exception {
        for (String[] client :
                new String[][] {{PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI}, {PASSEPORT_CLIENT_ID, PASSEPORT_REDIRECT_URI}
                }) {
            Jwt jwt = decodeViaJwks(tokensFor(ALICE_EMAIL, client[0], client[1]).access());
            assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofMinutes(30));
        }
        Pkce pkce = Pkce.generate();
        String code = queryParam(authorizeAndLogin(newBrowser(), authorizeUrl(pkce.challenge(), "s")), "code");
        assertThat(exchange(code, pkce.verifier()).body())
                .contains("access_token")
                .doesNotContain("refresh_token");
    }

    @Test
    void laSessionSeFermeApres8HeuresSansActivite() {
        assertThat(context.getBean(ServletContext.class).getSessionTimeout())
                .as("en minutes")
                .isEqualTo(8 * 60);
    }

    @Test
    void unJetonResteValableApresUnRedemarrage() throws Exception {
        String token =
                tokensFor(ALICE_EMAIL, PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI).access();
        try (ConfigurableApplicationContext restarted = new SpringApplication(BsfAuthApplication.class)
                .run(db.applicationArguments("--bsf.dev.password=" + PASSWORD))) {
            String published =
                    "http://127.0.0.1:" + restarted.getEnvironment().getProperty("local.server.port") + JWKS_PATH;
            Jwt jwt = NimbusJwtDecoder.withJwkSetUri(published).build().decode(token);
            assertThat(jwt.getSubject()).isEqualTo(ALICE.toString());
        }
    }

    @Test
    void seDeconnecterDuPortailFermeAussiLaSessionDuPasseport() throws Exception {
        HttpClient browser = newBrowser();
        Pkce pkce = Pkce.generate();
        String code = queryParam(authorizeAndLogin(browser, authorizeUrl(pkce.challenge(), "s")), "code");
        String idToken = jsonString(exchange(code, pkce.verifier()).body(), "id_token");

        assertThat(location(get(browser, logoutUrl(idToken, "http://localhost:4200/"))))
                .isEqualTo("http://localhost:4200/");

        String passeport = authorizeUrl(PASSEPORT_CLIENT_ID, PASSEPORT_REDIRECT_URI, pkce.challenge(), "r");
        assertThat(resolve(location(get(browser, passeport))).getPath()).isEqualTo("/login");
    }

    @Test
    void uneAdresseDeRetourNonDeclareeEstRefuseeEtLaSessionResteOuverte() throws Exception {
        HttpClient browser = newBrowser();
        Pkce pkce = Pkce.generate();
        String code = queryParam(authorizeAndLogin(browser, authorizeUrl(pkce.challenge(), "s")), "code");
        String idToken = jsonString(exchange(code, pkce.verifier()).body(), "id_token");

        assertThat(get(browser, logoutUrl(idToken, "http://ailleurs.exemple.test/"))
                        .statusCode())
                .isEqualTo(400);
        assertThat(location(get(browser, authorizeUrl(pkce.challenge(), "s")))).startsWith(PORTAIL_REDIRECT_URI);
    }

    private static String logoutUrl(String idToken, String returnTo) {
        return base + "/connect/logout?id_token_hint=" + enc(idToken) + "&post_logout_redirect_uri=" + enc(returnTo);
    }

    // ------------------------------------------------------------------ entités (BSF-97)

    @Test
    void sansJetonValideLaListeDesEntitesEstRefusee() throws Exception {
        assertThat(entities(null).statusCode()).isEqualTo(401);
        assertThat(entities("pas-un-jeton").statusCode()).isEqualTo(401);
        assertThat(entities(null).body()).contains("NON_AUTHENTIFIE");
    }

    @Test
    void toutUtilisateurConnecteLitLesEntitesTrieesParLibelle() throws Exception {
        String token = tokensFor(ALICE_EMAIL, PASSEPORT_CLIENT_ID, PASSEPORT_REDIRECT_URI)
                .access();
        HttpResponse<String> response = entities(token);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("""
                [{"code":"RELATION_CLIENT","label":"Direction de la relation client","active":true},\
                {"code":"DONNEES","label":"Direction des données","active":true},\
                {"code":"RESSOURCES_HUMAINES","label":"Direction des ressources humaines","active":true},\
                {"code":"RISQUES","label":"Direction des risques","active":true},\
                {"code":"DIGITAL","label":"Direction du digital","active":true}]""");
    }

    @Test
    void uneEntiteRetireeResteDansLaListeEtLesAccentsSuiventLOrdreFrancais() throws Exception {
        String token =
                tokensFor(ALICE_EMAIL, PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI).access();
        try (Connection owner = db.asOwner();
                Statement sql = owner.createStatement()) {
            sql.execute("INSERT INTO entity (code, label, active) VALUES ('ETUDES', 'Études', false), "
                    + "('ZONE', 'Zone fictive', true)");
            try {
                assertThat(entities(token).body())
                        .contains("{\"code\":\"ETUDES\",\"label\":\"Études\",\"active\":false}")
                        .containsSubsequence("DIGITAL", "ETUDES", "ZONE");
            } finally {
                sql.execute("DELETE FROM entity WHERE code IN ('ETUDES', 'ZONE')");
            }
        }
    }

    private static HttpResponse<String> entities(String token) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base + "/api/v1/entities"));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return newBrowser().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    // ------------------------------------------------------------------ outils : le « navigateur »

    private static HttpClient newBrowser() {
        return HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .cookieHandler(new CookieManager())
                .build();
    }

    private static String authorizeUrl(String challenge, String state) {
        return authorizeUrl(PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI, challenge, state);
    }

    private static String authorizeUrl(String clientId, String redirectUri, String challenge, String state) {
        String url = base + "/oauth2/authorize?response_type=code&client_id=" + clientId + "&redirect_uri="
                + enc(redirectUri) + "&scope=" + enc("openid profile email") + "&state=" + state;
        if (challenge != null) {
            url += "&code_challenge=" + challenge + "&code_challenge_method=S256";
        }
        return url;
    }

    /** Suit /oauth2/authorize ; si le serveur renvoie vers /login, connecte Alice puis reprend. Retourne l'URL de retour. */
    private static String authorizeAndLogin(HttpClient browser, String authorizeUrl) throws Exception {
        return authorizeAndLogin(browser, authorizeUrl, ALICE_EMAIL);
    }

    private static String authorizeAndLogin(HttpClient browser, String authorizeUrl, String email) throws Exception {
        return authorizeAndLogin(browser, authorizeUrl, email, PASSWORD);
    }

    private static String authorizeAndLogin(HttpClient browser, String authorizeUrl, String email, String password)
            throws Exception {
        String location = location(get(browser, authorizeUrl));
        if (resolve(location).getPath().equals("/login")) {
            String afterLogin = submitLogin(browser, authorizeUrl, email, password);
            assertThat(afterLogin).as("la connexion a échoué").doesNotContain("error");
            location = location(get(browser, resolve(afterLogin).toString()));
        }
        return location;
    }

    /** Ouvre /oauth2/authorize, remplit le formulaire de connexion et renvoie l'adresse où le serveur redirige. */
    private static String submitLogin(HttpClient browser, String authorizeUrl, String email) throws Exception {
        return submitLogin(browser, authorizeUrl, email, PASSWORD);
    }

    private static String submitLogin(HttpClient browser, String authorizeUrl, String email, String password)
            throws Exception {
        String loginPage = location(get(browser, authorizeUrl));
        String page = get(browser, resolve(loginPage).toString()).body();
        Matcher csrf = CSRF.matcher(page);
        assertThat(csrf.find())
                .as("jeton CSRF introuvable dans la page de connexion")
                .isTrue();
        return location(post(
                browser,
                base + "/login",
                "username=" + enc(email) + "&password=" + enc(password) + "&_csrf=" + enc(csrf.group(1))));
    }

    /** Connexion complète d'un utilisateur sur un client, puis échange du code. */
    private static Tokens tokensFor(String email, String clientId, String redirectUri) throws Exception {
        return tokensFor(email, PASSWORD, clientId, redirectUri);
    }

    private static Tokens tokensFor(String email, String password, String clientId, String redirectUri)
            throws Exception {
        Pkce pkce = Pkce.generate();
        String redirect = authorizeAndLogin(
                newBrowser(), authorizeUrl(clientId, redirectUri, pkce.challenge(), "s"), email, password);
        HttpResponse<String> response = exchange(clientId, redirectUri, queryParam(redirect, "code"), pkce.verifier());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return new Tokens(jsonString(response.body(), "access_token"), jsonString(response.body(), "id_token"));
    }

    private record Tokens(String access, String id) {}

    private static Jwt decodeViaJwks(String token) {
        NimbusJwtDecoder decoder =
                NimbusJwtDecoder.withJwkSetUri(base + JWKS_PATH).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(base));
        return decoder.decode(token);
    }

    private static HttpResponse<String> exchange(String code, String verifier) throws Exception {
        return exchange(PORTAIL_CLIENT_ID, PORTAIL_REDIRECT_URI, code, verifier);
    }

    private static HttpResponse<String> exchange(String clientId, String redirectUri, String code, String verifier)
            throws Exception {
        return post(
                newBrowser(),
                base + "/oauth2/token",
                "grant_type=authorization_code&code=" + enc(code) + "&redirect_uri=" + enc(redirectUri) + "&client_id="
                        + clientId + "&code_verifier=" + enc(verifier));
    }

    /**
     * En-tête Accept d'une vraie navigation de navigateur. Ne PAS y mettre application/json :
     * Spring Security ne mémorise pas une requête qui accepte du JSON (elle est traitée comme un
     * appel d'API), et après la connexion l'utilisateur est renvoyé vers « / » au lieu de
     * reprendre /oauth2/authorize. C'est ce qu'a révélé le premier passage du spike (02/11).
     */
    private static final String BROWSER_ACCEPT = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8";

    private static HttpResponse<String> get(HttpClient client, String url) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .header("Accept", BROWSER_ACCEPT)
                .GET()
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static HttpResponse<String> post(HttpClient client, String url, String formBody) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", BROWSER_ACCEPT)
                .POST(HttpRequest.BodyPublishers.ofString(formBody))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    /** Appel d'API : PUT JSON sur /api/v1/me/password, avec le jeton s'il est fourni. */
    private static HttpResponse<String> put(String accessToken, String json) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base + PASSWORD_PATH))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(json));
        if (accessToken != null) {
            request.header("Authorization", "Bearer " + accessToken);
        }
        return newBrowser().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String body(String current, String next) {
        return "{\"currentPassword\":\"" + current + "\",\"newPassword\":\"" + next + "\"}";
    }

    private static String location(HttpResponse<?> response) {
        assertThat(response.statusCode())
                .as("redirection attendue, reçu : " + response.body())
                .isBetween(300, 399);
        return response.headers().firstValue("Location").orElseThrow();
    }

    private static URI resolve(String location) {
        return URI.create(base).resolve(location);
    }

    private static String queryParam(String url, String name) {
        Matcher matcher = Pattern.compile("[?&]" + name + "=([^&]*)").matcher(url);
        return matcher.find() ? java.net.URLDecoder.decode(matcher.group(1), StandardCharsets.UTF_8) : null;
    }

    private static String jsonString(String json, String field) {
        Matcher matcher =
                Pattern.compile("\"" + field + "\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        assertThat(matcher.find()).as("champ " + field + " absent de : " + json).isTrue();
        return matcher.group(1);
    }

    private static String enc(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /** Couple PKCE (RFC 7636), méthode S256. */
    private record Pkce(String verifier, String challenge) {
        static Pkce generate() throws Exception {
            byte[] random = new byte[32];
            new SecureRandom().nextBytes(random);
            String verifier = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return new Pkce(verifier, Base64.getUrlEncoder().withoutPadding().encodeToString(digest));
        }
    }
}
