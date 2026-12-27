package fr.bsf.auth;

import static fr.bsf.auth.SecurityConfig.PORTAIL_CLIENT_ID;
import static fr.bsf.auth.SecurityConfig.PORTAIL_REDIRECT_URI;
import static org.assertj.core.api.Assertions.assertThat;

import fr.bsf.auth.db.TestPostgres;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Applications autorisées réglées par le fichier .env : le serveur démarre avec un Portail déclaré sur le
 * port 4300 au lieu de 4200. La nouvelle adresse est acceptée, l'ancienne refusée, au retour comme en CORS.
 */
class ClientsConfigTest {

    private static final String NOUVELLE_ORIGINE = "http://localhost:4300";
    private static final String NOUVELLE_ADRESSE = NOUVELLE_ORIGINE + "/callback";

    @TempDir
    static Path dir;

    private static TestPostgres.Database db;
    private static ConfigurableApplicationContext context;
    private static String base;

    @BeforeAll
    static void startServer() throws Exception {
        Path envFile = dir.resolve(".env");
        Files.writeString(envFile, """
            BSF_CORS_ALLOWED_ORIGINS=%s,http://localhost:4201
            BSF_PORTAIL_REDIRECT_URI=%s
            """.formatted(NOUVELLE_ORIGINE, NOUVELLE_ADRESSE));
        db = TestPostgres.newDatabase();
        context = new SpringApplication(BsfAuthApplication.class)
                .run(db.applicationArguments("--bsf.env-file=" + envFile.toAbsolutePath()));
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
    void laNouvelleAdresseDeRetourEstAcceptee() throws Exception {
        HttpResponse<String> response = authorize(NOUVELLE_ADRESSE);
        // Demande valide, utilisateur pas encore connecté : bsf-auth l'envoie sur la page de connexion.
        assertThat(response.statusCode()).isEqualTo(302);
        assertThat(response.headers().firstValue("Location"))
                .hasValueSatisfying(l -> assertThat(l).endsWith("/login"));
    }

    @Test
    void lAncienneAdresseDeRetourEstRefusee() throws Exception {
        assertThat(authorize(PORTAIL_REDIRECT_URI).statusCode()).isEqualTo(400);
    }

    @Test
    void lesOriginesCorsSuiventLeReglage() throws Exception {
        HttpResponse<String> nouvelle = preflight(NOUVELLE_ORIGINE);
        assertThat(nouvelle.statusCode()).isEqualTo(200);
        assertThat(nouvelle.headers().firstValue("Access-Control-Allow-Origin")).hasValue(NOUVELLE_ORIGINE);
        assertThat(preflight("http://localhost:4200").statusCode()).isEqualTo(403);
    }

    @Test
    void lOrigineDUneAdresseEstSchemaHotePort() {
        assertThat(SecurityConfig.originOf("http://localhost:4300/callback")).isEqualTo("http://localhost:4300");
        assertThat(SecurityConfig.originOf("https://portail.exemple.test/callback"))
                .isEqualTo("https://portail.exemple.test");
    }

    private static HttpResponse<String> authorize(String redirectUri) throws Exception {
        String url = base + "/oauth2/authorize?response_type=code&client_id=" + PORTAIL_CLIENT_ID
                + "&redirect_uri=" + URLEncoder.encode(redirectUri, StandardCharsets.UTF_8)
                + "&scope=openid&state=s&code_challenge=E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
                + "&code_challenge_method=S256";
        return HttpClient.newHttpClient()
                .send(
                        HttpRequest.newBuilder(URI.create(url))
                                .header("Accept", "text/html")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
    }

    private static HttpResponse<String> preflight(String origin) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/oauth2/token"))
                .header("Origin", origin)
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "content-type")
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    }
}
