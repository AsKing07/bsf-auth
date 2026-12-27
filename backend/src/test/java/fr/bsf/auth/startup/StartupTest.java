package fr.bsf.auth.startup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.nimbusds.jose.jwk.RSAKey;
import fr.bsf.auth.BsfAuthApplication;
import fr.bsf.auth.ExpiredAuthorizationsPurge;
import fr.bsf.auth.account.PasswordChangeService;
import fr.bsf.auth.db.TestPostgres;
import fr.bsf.auth.user.BsfUser;
import fr.bsf.auth.user.PasswordStore;
import fr.bsf.auth.user.UserDirectory;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * BSF-53 — Le service démarre sur une vraie base PostgreSQL : migrations, comptes créés au démarrage, refus de
 * démarrer, et ce qui survit à un redémarrage. Chaque test part d'une base neuve et vide.
 */
class StartupTest {

    private static final String DEV_PASSWORD = UUID.randomUUID().toString();
    private static final String DEV = "--BSF_DEV_PASSWORD=" + DEV_PASSWORD;
    private static final String NO_ADMIN_EMAIL = "--ADMIN_INITIAL_EMAIL=";
    private static final String NO_ADMIN_PASSWORD = "--ADMIN_INITIAL_PASSWORD=";

    private TestPostgres.Database db;

    @BeforeEach
    void newDatabase() throws SQLException {
        db = TestPostgres.newDatabase();
    }

    @AfterEach
    void dropDatabase() throws SQLException {
        db.close();
    }

    private ConfigurableApplicationContext start(String... arguments) {
        return new SpringApplication(BsfAuthApplication.class).run(db.applicationArguments(arguments));
    }

    private static JdbcClient jdbc(ConfigurableApplicationContext context) {
        return context.getBean(JdbcClient.class);
    }

    private static long count(ConfigurableApplicationContext context, String table) {
        return jdbc(context)
                .sql("SELECT count(*) FROM " + table)
                .query(Long.class)
                .single();
    }

    // ------------------------------------------------------------------ base et droits

    @Test
    void leServiceAppliqueLesMigrationsMaisTravailleAvecLeCompteRestreint() {
        try (ConfigurableApplicationContext context = start()) {
            assertThat(jdbc(context)
                            .sql("SELECT current_user")
                            .query(String.class)
                            .single())
                    .isEqualTo(db.appUser());
            assertThatThrownBy(() -> jdbc(context).sql("DELETE FROM app_user").update())
                    .rootCause()
                    .hasMessageContaining("permission denied");
        }
    }

    @Test
    void sansBaseLeServiceRefuseDeDemarrerEtDitQuoiFaire() {
        Throwable failure = catchThrowable(() -> start("--DB_URL=jdbc:postgresql://127.0.0.1:1/bsf_auth"));
        FailureAnalysis analysis = new DatabaseUnreachableAnalyzer().analyze(failure);
        assertThat(analysis.getDescription()).contains("DB_URL");
        assertThat(analysis.getAction()).contains("docker compose up");
    }

    @Test
    void unMotDePasseDeBaseRefuseEstExpliqueSansTrace() {
        // 28P01 : « password authentication failed », tel que PostgreSQL le renvoie.
        FailureAnalysis analysis = new DatabaseUnreachableAnalyzer()
                .analyze(new IllegalStateException(new SQLException("refusé", "28P01")));
        assertThat(analysis.getAction()).contains("DB_PASSWORD", "DB_MIGRATION_PASSWORD");
        assertThat(new DatabaseUnreachableAnalyzer()
                        .analyze(new IllegalStateException(new SQLException("autre", "42601"))))
                .as("une autre erreur SQL garde sa trace")
                .isNull();
    }

    // ------------------------------------------------------------------ premier administrateur (D-045, D-097)

    @Test
    void surUneBaseVideLePremierAdministrateurEstCreeEtDevraChangerSonMotDePasse() {
        try (ConfigurableApplicationContext context = start()) {
            BsfUser admin = context.getBean(UserDirectory.class)
                    .findByEmail(TestPostgres.ADMIN_EMAIL)
                    .orElseThrow();
            assertThat(admin.roles()).containsExactly("ADMINISTRATEUR");
            assertThat(admin.canSignIn()).isTrue();
            String hash = context.getBean(PasswordStore.class)
                    .find(admin.id())
                    .orElseThrow()
                    .encodedPassword();
            assertThat(hash).startsWith("{bcrypt}");
            assertThat(context.getBean(PasswordEncoder.class).matches(TestPostgres.ADMIN_PASSWORD, hash))
                    .isTrue();
            assertThat(jdbc(context)
                            .sql("SELECT must_change_password FROM app_user")
                            .query(Boolean.class)
                            .single())
                    .isTrue();
        }
    }

    @Test
    void unAdministrateurDejaEnBaseNEstNiRecreeNiExigeDansLesVariables() {
        start().close();
        try (ConfigurableApplicationContext context = start(NO_ADMIN_EMAIL, NO_ADMIN_PASSWORD)) {
            assertThat(count(context, "app_user")).isEqualTo(1);
        }
        try (ConfigurableApplicationContext context = start("--ADMIN_INITIAL_EMAIL=autre@exemple.test")) {
            assertThat(count(context, "app_user"))
                    .as("la variable ne sert qu'une fois")
                    .isEqualTo(1);
        }
    }

    @Test
    void sansAdministrateurNiVariablesLeServiceRefuseDeDemarrer() {
        for (String missing : List.of(NO_ADMIN_EMAIL, NO_ADMIN_PASSWORD)) {
            FailureAnalysis analysis = refusal(missing, DEV);
            assertThat(analysis.getDescription()).contains("ADMIN_INITIAL_EMAIL", "ADMIN_INITIAL_PASSWORD");
        }
        // Rien n'est créé à moitié : la base reste sans compte.
        try (ConfigurableApplicationContext context = start()) {
            assertThat(count(context, "app_user")).isEqualTo(1);
        }
    }

    @Test
    void uneVariableInvalideEstRefuseeSansAfficherLeMotDePasse() {
        String tooShort = "x".repeat(11);
        assertThat(refusal("--ADMIN_INITIAL_PASSWORD=" + tooShort).getDescription())
                .contains("ADMIN_INITIAL_PASSWORD")
                .doesNotContain(tooShort);
        assertThat(refusal("--ADMIN_INITIAL_EMAIL=pas-une-adresse").getDescription())
                .contains("ADMIN_INITIAL_EMAIL");
        assertThat(refusal(DEV, "--ADMIN_INITIAL_EMAIL=Alice.Martin@exemple.test")
                        .getDescription())
                .as("un compte existant ne devient pas administrateur")
                .contains("déjà l'adresse d'un compte");
    }

    @Test
    void unAdministrateurDesactiveNeComptePasPourLeDemarrage() {
        try (ConfigurableApplicationContext context = start()) {
            jdbc(context)
                    .sql("UPDATE app_user SET status = 'DESACTIVE', deactivated_at = now()")
                    .update();
        }
        refusal(NO_ADMIN_EMAIL, NO_ADMIN_PASSWORD);
        try (ConfigurableApplicationContext context = start("--ADMIN_INITIAL_EMAIL=secours@exemple.test")) {
            assertThat(count(context, "app_user")).isEqualTo(2);
        }
    }

    private FailureAnalysis refusal(String... arguments) {
        Throwable failure = catchThrowable(() -> start(arguments).close());
        assertThat(failure).as("le démarrage devait être refusé").isNotNull();
        FailureAnalysis analysis = new StartupRefusedAnalyzer().analyze(failure);
        assertThat(analysis).as("cause inattendue : " + failure).isNotNull();
        return analysis;
    }

    // ------------------------------------------------------------------ clé de signature (ADR-003)

    private static final String NO_KEY = "--JWT_SIGNING_KEY_PATH=";

    @Test
    void laMemeCleEstPublieeApresUnRedemarrage() {
        String before;
        try (ConfigurableApplicationContext context = start()) {
            before = publicKey(context);
        }
        try (ConfigurableApplicationContext context = start()) {
            assertThat(publicKey(context)).isEqualTo(before).contains("\"kid\"");
        }
    }

    @Test
    void enDeveloppementSansFichierLaCleEstTemporaire() {
        String before;
        try (ConfigurableApplicationContext context = start(DEV, NO_KEY)) {
            before = publicKey(context);
        }
        try (ConfigurableApplicationContext context = start(DEV, NO_KEY)) {
            assertThat(publicKey(context)).isNotEqualTo(before);
        }
    }

    @Test
    void horsDuDeveloppementLeFichierDeCleEstObligatoire() {
        FailureAnalysis analysis = refusal(NO_KEY);
        assertThat(analysis.getDescription()).contains("JWT_SIGNING_KEY_PATH");
        assertThat(analysis.getAction()).contains("docs/configuration.md", "BSF_DEV_PASSWORD");
    }

    @Test
    void unFichierDeCleInutilisableEstRefuseSansEnAfficherLeContenu() {
        assertThat(refusal(NO_KEY + "/introuvable/cle.pem").getDescription()).contains("introuvable");
        assertThat(refusal(NO_KEY + TestSigningKey.write(TestSigningKey.pem(1024)))
                        .getDescription())
                .contains("trop courte");
        String content = "contenu-secret";
        for (String file : List.of(
                "",
                content,
                TestSigningKey.envelope("PRIVATE KEY", content),
                TestSigningKey.envelope("RSA PRIVATE KEY", content))) {
            Throwable failure = catchThrowable(() -> start(NO_KEY + TestSigningKey.write(file)));
            assertThat(new StartupRefusedAnalyzer().analyze(failure).getDescription())
                    .contains("PKCS#8");
            assertThat(stackTrace(failure)).doesNotContain(content);
        }
    }

    private static String publicKey(ConfigurableApplicationContext context) {
        return context.getBean(RSAKey.class).toPublicJWK().toJSONString();
    }

    private static String stackTrace(Throwable failure) {
        StringWriter out = new StringWriter();
        failure.printStackTrace(new PrintWriter(out));
        return out.toString();
    }

    // ------------------------------------------------------------------ comptes fictifs (D-104)

    @Test
    void sansMotDePasseDeDeveloppementAucunCompteFictifNExiste() {
        try (ConfigurableApplicationContext context = start()) {
            assertThat(context.getBean(UserDirectory.class).findByEmail("alice.martin@exemple.test"))
                    .isEmpty();
            assertThat(count(context, "app_user")).isEqualTo(1);
        }
    }

    @Test
    void lesComptesFictifsSontCreesTelsQuels() {
        try (ConfigurableApplicationContext context = start(DEV)) {
            UserDirectory directory = context.getBean(UserDirectory.class);
            for (BsfUser expected : DevAccounts.ALL) {
                BsfUser actual = directory.findById(expected.id()).orElseThrow();
                assertThat(actual)
                        .usingRecursiveComparison()
                        .ignoringCollectionOrder()
                        .isEqualTo(expected);
            }
        }
    }

    /** L'administrateur vient du .env. Tous les autres rôles du contrat doivent pouvoir être essayés. */
    @Test
    void chaqueRoleAUnCompteFictifActif() {
        assertThat(DevAccounts.ALL.stream().filter(BsfUser::canSignIn).flatMap((user) -> user.roles().stream()))
                .contains(
                        "RESPONSABLE_PEDAGOGIQUE",
                        "REFERENT_M2I",
                        "REFERENT_MAALSI",
                        "PORTEUR",
                        "ALTERNANT",
                        "TUTEUR",
                        "EXPERT");
    }

    // ------------------------------------------------------------------ ce qui survit à un redémarrage

    @Test
    void unMotDePasseChangeEtUnRoleRetireSurviventAuRedemarrage() {
        String newPassword = "nouveau-" + UUID.randomUUID();
        try (ConfigurableApplicationContext context = start(DEV)) {
            context.getBean(PasswordChangeService.class).change(DevAccounts.HUGO, DEV_PASSWORD, newPassword);
            jdbc(context).sql("""
                    UPDATE user_role SET revoked_at = now(), revoked_by = :fanny
                     WHERE user_id = :fanny AND role_code = 'PORTEUR'""").param("fanny", DevAccounts.FANNY).update();
        }
        try (ConfigurableApplicationContext context = start(DEV)) {
            PasswordStore.Credential credential =
                    context.getBean(PasswordStore.class).find(DevAccounts.HUGO).orElseThrow();
            PasswordEncoder encoder = context.getBean(PasswordEncoder.class);
            assertThat(encoder.matches(newPassword, credential.encodedPassword()))
                    .isTrue();
            assertThat(encoder.matches(DEV_PASSWORD, credential.encodedPassword()))
                    .isFalse();
            assertThat(credential.changedAt()).isBetween(Instant.now().minusSeconds(120), Instant.now());
            assertThat(context.getBean(UserDirectory.class)
                            .findById(DevAccounts.FANNY)
                            .orElseThrow()
                            .roles())
                    .containsExactly("RESPONSABLE_PEDAGOGIQUE");
        }
    }

    @Test
    void changerSonMotDePasseLeveLObligationDeLeChanger() {
        try (ConfigurableApplicationContext context = start()) {
            UUID admin = context.getBean(UserDirectory.class)
                    .findByEmail(TestPostgres.ADMIN_EMAIL)
                    .orElseThrow()
                    .id();
            context.getBean(PasswordChangeService.class)
                    .change(admin, TestPostgres.ADMIN_PASSWORD, "nouveau-" + UUID.randomUUID());
            assertThat(jdbc(context)
                            .sql("SELECT must_change_password FROM app_user")
                            .query(Boolean.class)
                            .single())
                    .isFalse();
        }
    }

    @Test
    void seulesLesAutorisationsExpireesDepuisPlusDUnJourSontSupprimees() {
        try (ConfigurableApplicationContext context = start()) {
            authorization(context, "ancienne", "now() - interval '3 days'", "now() - interval '2 days'");
            authorization(context, "recente", "now() - interval '3 days'", "now() - interval '1 hour'");
            authorization(context, "valable", "now() - interval '3 days'", "now() + interval '5 minutes'");
            assertThat(context.getBean(ExpiredAuthorizationsPurge.class).purge())
                    .isEqualTo(1);
            assertThat(jdbc(context)
                            .sql("SELECT id FROM oauth2_authorization")
                            .query(String.class)
                            .list())
                    .containsExactlyInAnyOrder("recente", "valable");
        }
    }

    private static void authorization(
            ConfigurableApplicationContext context, String id, String codeExpiry, String tokenExpiry) {
        jdbc(context)
                .sql("""
                INSERT INTO oauth2_authorization (id, registered_client_id, principal_name, authorization_grant_type,
                                                  authorization_code_expires_at, access_token_expires_at)
                VALUES (:id, 'portail-dev', 'fictif', 'authorization_code', %s, %s)""".formatted(codeExpiry, tokenExpiry))
                .param("id", id)
                .update();
    }
}
