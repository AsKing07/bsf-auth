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
    static class EmptyConfig {
    }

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
        try (ConfigurableApplicationContext context = start(Map.of("BSF_DEV_PASSWORD", "depuis-l-environnement"), envFile)) {
            assertThat(context.getEnvironment().getProperty("bsf.dev.password")).isEqualTo("depuis-l-environnement");
        }
    }

    @Test
    void sansFichierNiVariableLeMotDePasseResteIntrouvable() throws Exception {
        try (ConfigurableApplicationContext context = start(Map.of(), dir.resolve("absent.env"))) {
            assertThatThrownBy(() -> context.getEnvironment().getProperty("bsf.dev.password"))
                .hasMessageContaining("BSF_DEV_PASSWORD");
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
