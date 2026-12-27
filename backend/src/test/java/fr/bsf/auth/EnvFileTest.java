package fr.bsf.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.StandardEnvironment;

/**
 * Lecture du fichier .env local (application.properties). Seule la configuration est chargée, sans
 * serveur. L'environnement du système est simulé, pour ne dépendre ni du poste ni de son .env réel.
 */
class EnvFileTest {

    @Configuration
    static class EmptyConfig {}

    @TempDir
    Path dir;

    @Test
    void leFichierEnvFournitLeMotDePasse() throws Exception {
        Path envFile = write("BSF_DEV_PASSWORD=depuis-le-fichier\nDB_URL=jdbc:postgresql://localhost:5432/bsf_auth\n");
        try (ConfigurableApplicationContext context = start(Map.of(), envFile)) {
            assertThat(context.getEnvironment().getProperty("bsf.dev.password")).isEqualTo("depuis-le-fichier");
        }
    }

    @Test
    void uneVraieVariableDEnvironnementPasseAvantLeFichier() throws Exception {
        Path envFile = write("BSF_DEV_PASSWORD=depuis-le-fichier\n");
        try (ConfigurableApplicationContext context =
                start(Map.of("BSF_DEV_PASSWORD", "depuis-l-environnement"), envFile)) {
            assertThat(context.getEnvironment().getProperty("bsf.dev.password")).isEqualTo("depuis-l-environnement");
        }
    }

    @Test
    void sansFichierNiVariableAucunCompteFictifNEstDemande() throws Exception {
        try (ConfigurableApplicationContext context = start(Map.of(), dir.resolve("absent.env"))) {
            assertThat(context.getEnvironment().getProperty("bsf.dev.password")).isEmpty();
        }
    }

    @Test
    void sansFichierNiVariableLesMotsDePasseDeLaBaseRestentIntrouvables() throws Exception {
        try (ConfigurableApplicationContext context = start(Map.of(), dir.resolve("absent.env"))) {
            assertThatThrownBy(() -> context.getEnvironment().getProperty("spring.datasource.password"))
                    .hasMessageContaining("DB_PASSWORD");
            assertThatThrownBy(() -> context.getEnvironment().getProperty("spring.flyway.password"))
                    .hasMessageContaining("DB_MIGRATION_PASSWORD");
        }
    }

    @Test
    void leFichierEnvDonneDeuxComptesDeBaseDistincts() throws Exception {
        Path envFile =
                write("DB_USER=service\nDB_PASSWORD=a\nDB_MIGRATION_USER=proprietaire\nDB_MIGRATION_PASSWORD=b\n");
        try (ConfigurableApplicationContext context = start(Map.of(), envFile)) {
            assertThat(context.getEnvironment().getProperty("spring.datasource.username"))
                    .isEqualTo("service");
            assertThat(context.getEnvironment().getProperty("spring.flyway.user"))
                    .isEqualTo("proprietaire");
            assertThat(context.getEnvironment().getProperty("spring.flyway.placeholders.appRole"))
                    .isEqualTo("service");
        }
    }

    @Test
    void sansReglageLesApplicationsSontCellesDuDeveloppementLocal() throws Exception {
        try (ConfigurableApplicationContext context = start(Map.of(), dir.resolve("absent.env"))) {
            assertThat(context.getEnvironment().getProperty("bsf.cors.allowed-origins"))
                    .isEqualTo("http://localhost:4200,http://localhost:4201");
            assertThat(context.getEnvironment().getProperty("bsf.clients.portail.redirect-uri"))
                    .isEqualTo("http://localhost:4200/callback");
            assertThat(context.getEnvironment().getProperty("bsf.clients.passeport.redirect-uri"))
                    .isEqualTo("http://localhost:4201/callback");
        }
    }

    @Test
    void leFichierEnvReglesLesOriginesEtLesAdressesDeRetour() throws Exception {
        Path envFile = write("""
            BSF_CORS_ALLOWED_ORIGINS=http://localhost:4300,http://localhost:4301
            BSF_PORTAIL_REDIRECT_URI=http://localhost:4300/callback
            BSF_PASSEPORT_REDIRECT_URI=http://localhost:4301/callback
            """);
        try (ConfigurableApplicationContext context = start(Map.of(), envFile)) {
            assertThat(context.getEnvironment().getProperty("bsf.cors.allowed-origins"))
                    .isEqualTo("http://localhost:4300,http://localhost:4301");
            assertThat(context.getEnvironment().getProperty("bsf.clients.portail.redirect-uri"))
                    .isEqualTo("http://localhost:4300/callback");
            assertThat(context.getEnvironment().getProperty("bsf.clients.passeport.redirect-uri"))
                    .isEqualTo("http://localhost:4301/callback");
        }
    }

    private Path write(String content) throws Exception {
        Path file = dir.resolve(".env");
        Files.writeString(file, content);
        return file;
    }

    private static ConfigurableApplicationContext start(Map<String, Object> systemEnv, Path envFile) {
        StandardEnvironment environment = new StandardEnvironment() {
            @Override
            public Map<String, Object> getSystemEnvironment() {
                return systemEnv;
            }
        };
        return new SpringApplicationBuilder(EmptyConfig.class)
                .web(WebApplicationType.NONE)
                .environment(environment)
                .run("--bsf.env-file=" + envFile.toAbsolutePath());
    }
}
