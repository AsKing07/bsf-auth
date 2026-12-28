package fr.bsf.auth;

import static fr.bsf.auth.SecurityConfig.PORTAIL_CLIENT_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import fr.bsf.auth.db.TestPostgres;
import fr.bsf.auth.startup.PublicAddress;
import fr.bsf.auth.startup.StartupRefusedException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

/** BSF-105 — Le service hébergé derrière un relais HTTPS : émetteur des jetons, redirections et cookie. */
class PublicAddressTest {

    private static final String PUBLIC_URL = "https://auth.exemple.test";

    private static TestPostgres.Database db;
    private static ConfigurableApplicationContext context;
    private static String base;

    @BeforeAll
    static void startServer() throws Exception {
        db = TestPostgres.newDatabase();
        context = new SpringApplication(BsfAuthApplication.class)
                .run(db.applicationArguments("--BSF_PUBLIC_URL=" + PUBLIC_URL));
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

    @Test
    void lEmetteurEstLAdressePubliqueEtNonCelleDeLaRequete() throws Exception {
        assertThat(get("/.well-known/openid-configuration", "http").body())
                .contains("\"issuer\":\"" + PUBLIC_URL + "\"", PUBLIC_URL + "/oauth2/token")
                .doesNotContain("127.0.0.1");
    }

    @Test
    void derriereLeRelaisLesRedirectionsEtLeCookieSontEnHttps() throws Exception {
        HttpResponse<String> response = authorize("https");
        assertThat(response.headers().firstValue("Location").orElseThrow())
                .startsWith("https://")
                .endsWith("/login");
        assertThat(response.headers().firstValue("Set-Cookie").orElseThrow()).contains("Secure", "HttpOnly");
    }

    @Test
    void sansHttpsLeCookieResteUtilisableSurUnPoste() throws Exception {
        HttpResponse<String> response = authorize("http");
        assertThat(response.headers().firstValue("Location").orElseThrow()).startsWith("http://");
        assertThat(response.headers().firstValue("Set-Cookie").orElseThrow()).doesNotContain("Secure");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "http://auth.exemple.test",
                "https://auth.exemple.test/",
                "https://auth.exemple.test/connexion",
                "https://auth.exemple.test?a=b",
                "https://moi@auth.exemple.test",
                "auth.exemple.test",
                "https://",
                "n'importe quoi"
            })
    void uneAdresseMalEcriteArreteLeDemarrage(String address) {
        assertThatThrownBy(() -> PublicAddress.check(address))
                .isInstanceOf(StartupRefusedException.class)
                .hasMessageContaining("BSF_PUBLIC_URL");
    }

    @Test
    void uneAdresseVideOuLocaleEstAcceptee() {
        assertThat(PublicAddress.check(" ")).isNull();
        assertThat(PublicAddress.check("http://localhost:9000")).isEqualTo("http://localhost:9000");
        assertThat(PublicAddress.check(PUBLIC_URL + ":8443")).isEqualTo(PUBLIC_URL + ":8443");
    }

    private static HttpResponse<String> authorize(String proto) throws Exception {
        return get(
                "/oauth2/authorize?response_type=code&client_id=" + PORTAIL_CLIENT_ID
                        + "&redirect_uri=http://localhost:4200/callback&scope=openid&state=s"
                        + "&code_challenge=E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM&code_challenge_method=S256",
                proto);
    }

    /** Une requête telle que le relais de l'hébergeur la transmet : en HTTP, avec le protocole d'origine en en-tête. */
    private static HttpResponse<String> get(String path, String proto) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(base + path))
                .header("Accept", path.startsWith("/oauth2") ? "text/html" : "application/json")
                .header("X-Forwarded-For", "203.0.113.7")
                .header("X-Forwarded-Proto", proto)
                .build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    }
}
