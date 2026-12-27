package fr.bsf.auth.swagger;

import static org.assertj.core.api.Assertions.assertThat;

import fr.bsf.auth.BsfAuthApplication;
import fr.bsf.auth.db.TestPostgres;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

/** BSF-104 — La page Swagger : là quand on la demande, absente sinon, et sans effet sur la sécurité. */
class SwaggerTest {

    private static final HttpClient HTTP =
            HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build();

    private static TestPostgres.Database database;

    @BeforeAll
    static void createDatabase() throws Exception {
        database = TestPostgres.newDatabase();
    }

    @AfterAll
    static void dropDatabase() throws Exception {
        database.close();
    }

    @Test
    void activeeElleSOuvreSansSeConnecterMaisLApiResteFermee() throws Exception {
        try (ConfigurableApplicationContext application = start("true")) {
            HttpResponse<String> page = get(application, "/");
            assertThat(page.statusCode()).isEqualTo(200);
            assertThat(page.uri().getPath()).startsWith("/swagger-ui/");

            String api = get(application, "/v3/api-docs").body();
            assertThat(api).contains("/api/v1/entities", "Lister les entités", "Changer son mot de passe", "ApiError");
            assertThat(api).as("la page de connexion n'est pas une route d'API").doesNotContain("\"/login\"");

            assertThat(get(application, "/api/v1/entities").statusCode()).isEqualTo(401);
            assertThat(get(application, "/autre").uri().getPath()).isEqualTo("/login");
        }
    }

    @Test
    void sansLaVariableElleNExistePas() throws Exception {
        for (String value : new String[] {"", "false"}) {
            try (ConfigurableApplicationContext application = start(value)) {
                for (String path : new String[] {"/", "/swagger-ui/index.html", "/v3/api-docs"}) {
                    assertThat(get(application, path).uri().getPath())
                            .as("BSF_SWAGGER=\"%s\" %s", value, path)
                            .isEqualTo("/login");
                }
            }
        }
    }

    private static ConfigurableApplicationContext start(String swagger) {
        return SpringApplication.run(
                BsfAuthApplication.class,
                database.applicationArguments("--BSF_SWAGGER=" + swagger, "--BSF_SWAGGER_OPEN_BROWSER=false"));
    }

    private static HttpResponse<String> get(ConfigurableApplicationContext application, String path) throws Exception {
        String port = application.getEnvironment().getProperty("local.server.port");
        return HTTP.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
