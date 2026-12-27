package fr.bsf.auth.db;

import fr.bsf.auth.startup.TestSigningKey;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Un vrai PostgreSQL 18 pour les tests, jamais une base simulée (ADR-002 : Testcontainers, pas H2).
 *
 * <p>Un seul serveur par exécution des tests ; chaque appel à {@link #newDatabase()} y crée une base <strong>vide
 * et jetable</strong>, avec son propre compte applicatif. Deux sources possibles pour le serveur :
 * <ul>
 *   <li>par défaut, un conteneur Docker {@value #IMAGE} lancé par Testcontainers (Docker est requis, ADR-002) ;</li>
 *   <li>si la variable {@code BSF_TEST_POSTGRES_URL} est définie (URL JDBC d'un serveur PostgreSQL 18 avec un compte
 *       autorisé à créer bases et rôles, ex. {@code jdbc:postgresql://localhost:5432/postgres?user=postgres}), ce
 *       serveur-là. Les tests n'y touchent à aucune base existante : ils créent les leurs, puis les suppriment.</li>
 * </ul>
 */
public final class TestPostgres {

    /** Même version majeure que l'environnement local (BSF-52) ; version mineure épinglée, jamais {@code latest}. */
    static final String IMAGE = "postgres:18.6";

    /** Premier administrateur des tests : adresse fictive, mot de passe tiré au hasard à chaque exécution. */
    public static final String ADMIN_EMAIL = "admin@exemple.test";

    public static final String ADMIN_PASSWORD = UUID.randomUUID().toString();

    private static final String EXTERNAL_URL = System.getenv("BSF_TEST_POSTGRES_URL");

    private static PostgreSQLContainer container;

    private TestPostgres() {}

    /** Une base vide, son propriétaire (le compte de migration) et un compte applicatif aux droits restreints. */
    public record Database(String url, String ownerUser, String ownerPassword, String appUser, String appPassword)
            implements AutoCloseable {

        public Connection asOwner() throws SQLException {
            return DriverManager.getConnection(url, ownerUser, ownerPassword);
        }

        Connection asApplication() throws SQLException {
            return DriverManager.getConnection(url, appUser, appPassword);
        }

        /**
         * Arguments qui branchent le service sur cette base, par les mêmes variables que le fichier .env. Un argument
         * passe avant l'environnement : la base locale du poste n'est jamais touchée. Le .env n'est pas lu.
         */
        public String[] applicationArguments(String... others) {
            Map<String, String> arguments = new LinkedHashMap<>();
            Stream.concat(
                            Stream.of(
                                    "--server.port=0",
                                    "--bsf.env-file=target/aucun-env-pour-les-tests",
                                    "--DB_URL=" + url,
                                    "--DB_USER=" + appUser,
                                    "--DB_PASSWORD=" + appPassword,
                                    "--DB_MIGRATION_USER=" + ownerUser,
                                    "--DB_MIGRATION_PASSWORD=" + ownerPassword,
                                    "--BSF_DEV_PASSWORD=",
                                    "--JWT_SIGNING_KEY_PATH=" + TestSigningKey.file(),
                                    "--ADMIN_INITIAL_EMAIL=" + ADMIN_EMAIL,
                                    "--ADMIN_INITIAL_PASSWORD=" + ADMIN_PASSWORD),
                            Stream.of(others))
                    // Le dernier gagne : Spring réunirait deux valeurs du même argument par une virgule.
                    .forEach((argument) -> arguments.put(argument.substring(0, argument.indexOf('=')), argument));
            return arguments.values().toArray(String[]::new);
        }

        /** Les migrations de {@code src/main/resources/db/migration}, comme au démarrage de l'application. */
        Flyway flyway() {
            return configuration().load();
        }

        /** Les mêmes migrations, mais seulement jusqu'à la version donnée. */
        Flyway flywayUpTo(String version) {
            return configuration().target(version).load();
        }

        private FluentConfiguration configuration() {
            return Flyway.configure()
                    .dataSource(url, ownerUser, ownerPassword)
                    .locations("classpath:db/migration")
                    .placeholders(Map.of("appRole", appUser))
                    .cleanDisabled(true);
        }

        @Override
        public void close() throws SQLException {
            String name = url.substring(url.lastIndexOf('/') + 1);
            try (Connection admin = admin();
                    Statement sql = admin.createStatement()) {
                sql.execute("DROP DATABASE IF EXISTS " + name + " WITH (FORCE)");
                sql.execute("DROP ROLE IF EXISTS " + appUser);
            }
        }
    }

    public static synchronized Database newDatabase() throws SQLException {
        String suffix =
                UUID.randomUUID().toString().replace("-", "").substring(0, 12).toLowerCase(Locale.ROOT);
        String name = "bsf_test_" + suffix;
        String appUser = "bsf_app_" + suffix;
        String appPassword = UUID.randomUUID().toString();
        try (Connection admin = admin();
                Statement sql = admin.createStatement()) {
            sql.execute("CREATE DATABASE " + name);
            sql.execute("CREATE ROLE " + appUser + " LOGIN PASSWORD '" + appPassword + "'");
        }
        String url = serverUrl().replaceFirst("/[^/?]*(\\?.*)?$", "/" + name);
        return new Database(url, adminUser(), adminPassword(), appUser, appPassword);
    }

    private static Connection admin() throws SQLException {
        return DriverManager.getConnection(serverUrl(), adminUser(), adminPassword());
    }

    private static String serverUrl() {
        if (EXTERNAL_URL != null) {
            return EXTERNAL_URL;
        }
        return server().getJdbcUrl();
    }

    private static String adminUser() {
        return EXTERNAL_URL != null ? queryParameter("user", "postgres") : server().getUsername();
    }

    private static String adminPassword() {
        return EXTERNAL_URL != null ? queryParameter("password", "") : server().getPassword();
    }

    private static String queryParameter(String key, String fallback) {
        int query = EXTERNAL_URL.indexOf('?');
        if (query >= 0) {
            for (String pair : EXTERNAL_URL.substring(query + 1).split("&")) {
                String[] kv = pair.split("=", 2);
                if (kv.length == 2 && kv[0].equals(key)) {
                    return kv[1];
                }
            }
        }
        return fallback;
    }

    private static synchronized PostgreSQLContainer server() {
        if (container == null) {
            container = new PostgreSQLContainer(IMAGE);
            container.start();
        }
        return container;
    }
}
