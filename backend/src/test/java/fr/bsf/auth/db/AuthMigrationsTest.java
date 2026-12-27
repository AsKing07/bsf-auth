package fr.bsf.auth.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import fr.bsf.auth.user.AccountStatus;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * BSF-53 — Les migrations de bsf-auth, appliquées par Flyway sur un vrai PostgreSQL 18.
 *
 * <p>Ces tests prouvent ce que la <strong>base</strong> garantit seule : aucun compte créé par migration, états
 * des comptes, unicité de l'adresse, un tuteur actif par alternant, un jeton valable par parcours, et les droits
 * du compte applicatif (aucune suppression de compte). Ils ne démarrent pas le service : voir
 * {@code StartupTest}. Toutes les données sont fictives et générées.
 */
class AuthMigrationsTest {

    private static final String CHECK_VIOLATION = "23514";
    private static final String UNIQUE_VIOLATION = "23505";
    private static final String FOREIGN_KEY_VIOLATION = "23503";
    private static final String INSUFFICIENT_PRIVILEGE = "42501";

    /** Haché bidon, au format d'un DelegatingPasswordEncoder : aucun vrai mot de passe dans les tests. */
    private static final String FAKE_HASH = "{noop}pas-un-vrai-mot-de-passe";

    private static TestPostgres.Database db;

    @BeforeAll
    static void migrate() throws SQLException {
        db = TestPostgres.newDatabase();
        db.flyway().migrate();
    }

    @AfterAll
    static void dropDatabase() throws SQLException {
        if (db != null) {
            db.close();
        }
    }

    // ============================================================== schéma reconstruit depuis zéro

    @Test
    void uneBaseVideRecoitLesSixTablesDuModeleEtCellesDuServeurDAutorisation() throws SQLException {
        assertThat(queryStrings("""
                SELECT table_name FROM information_schema.tables
                 WHERE table_schema = 'public' AND table_name <> 'flyway_schema_history' ORDER BY table_name"""))
                .containsExactly(
                        "app_user",
                        "entity",
                        "oauth2_authorization",
                        "oauth2_authorization_consent",
                        "oauth2_registered_client",
                        "one_time_token",
                        "role",
                        "tutorship",
                        "user_role");
        assertThat(db.flyway().info().current().getVersion()).isEqualTo(MigrationVersion.fromVersion("6"));
    }

    @Test
    void rg22AucuneMigrationNeCreeDeCompte() throws SQLException {
        assertThat(queryString("SELECT count(*) FROM app_user")).isEqualTo("0");
        assertThat(queryString("SELECT count(*) FROM user_role")).isEqualTo("0");
        assertThat(queryString("SELECT count(*) FROM oauth2_registered_client")).isEqualTo("0");
    }

    @Test
    void leCatalogueDesRolesEstCeluiDuContratPublie() throws SQLException {
        // bsf-contracts/auth/openapi.yaml, schéma RoleCode (BSF-11).
        assertThat(queryStrings("SELECT code FROM role ORDER BY code"))
                .containsExactlyInAnyOrder(
                        "ADMINISTRATEUR",
                        "RESPONSABLE_PEDAGOGIQUE",
                        "REFERENT_M2I",
                        "REFERENT_MAALSI",
                        "PORTEUR",
                        "ALTERNANT",
                        "TUTEUR",
                        "EXPERT");
    }

    @Test
    void uneBaseMigreeEnUneFoisEstIdentiqueAUneBaseMigreePasAPas() throws SQLException {
        try (TestPostgres.Database stepByStep = TestPostgres.newDatabase()) {
            for (String version : List.of("1", "2", "3", "4", "5", "6")) {
                stepByStep.flywayUpTo(version).migrate();
            }
            List<String> reference = SchemaFingerprint.of(db);
            assertThat(reference)
                    .as("empreinte non vide : la comparaison n'est pas vide de sens")
                    .hasSizeGreaterThan(100);
            assertThat(SchemaFingerprint.of(stepByStep)).isEqualTo(reference);
        }
    }

    @Test
    void uneMigrationDejaAppliqueeNeSeRejouePas() {
        assertThat(db.flyway().migrate().migrationsExecuted).isZero();
        assertThatCode(() -> db.flyway().validate()).doesNotThrowAnyException();
    }

    // ============================================================== comptes

    @Nested
    class Comptes {

        @Test
        void lEnumJavaEtLaContrainteDeLaBaseListentLesMemesEtats() throws SQLException {
            Set<String> javaStates = new LinkedHashSet<>();
            Arrays.stream(AccountStatus.values()).map(Enum::name).forEach(javaStates::add);
            assertThat(checkValues("app_user_status_check")).isEqualTo(javaStates);
        }

        @ParameterizedTest
        @ValueSource(strings = {"SUPPRIME", "actif", "ACTIVE", ""})
        void unEtatDeCompteInconnuEstRefuse(String status) {
            assertRejected(CHECK_VIOLATION, () -> exec("""
                    INSERT INTO app_user (email, last_name, first_name, status, password_hash)
                    VALUES (?, 'Fictif', 'Compte', ?, ?)""", email(), status, FAKE_HASH));
        }

        @Test
        void unNouveauCompteEstInviteEtSansMotDePasse() throws SQLException {
            UUID user = user("INVITE", null);
            assertThat(queryString("SELECT status FROM app_user WHERE id = ?", user))
                    .isEqualTo("INVITE");
            assertThat(queryString("SELECT password_hash FROM app_user WHERE id = ?", user))
                    .isNull();
        }

        @Test
        void unCompteActifALeMotDePasseObligatoire() {
            assertRejected(CHECK_VIOLATION, () -> user("ACTIF", null));
            assertThatCode(() -> user("ACTIF", FAKE_HASH)).doesNotThrowAnyException();
        }

        @Test
        void lAdresseEstUniqueSansTenirCompteDeLaCasse() throws SQLException {
            String address = "camille." + UUID.randomUUID() + "@exemple.test";
            exec("INSERT INTO app_user (email, last_name, first_name) VALUES (?, 'Fictif', 'Camille')", address);
            assertRejected(
                    UNIQUE_VIOLATION,
                    () -> exec(
                            "INSERT INTO app_user (email, last_name, first_name) VALUES (?, 'Fictif', 'Camille')",
                            address.toUpperCase()));
        }

        @ParameterizedTest
        @ValueSource(strings = {"sans-arobase", "deux@@exemple.test", "espace dans@exemple.test", "x@sans-point"})
        void uneAdresseMalFormeeEstRefusee(String address) {
            assertRejected(
                    CHECK_VIOLATION,
                    () -> exec(
                            "INSERT INTO app_user (email, last_name, first_name) VALUES (?, 'Fictif', 'Compte')",
                            address));
        }

        @Test
        void d068LaFormationNeConnaitQueM2IEtMaalsi() {
            assertRejected(
                    CHECK_VIOLATION,
                    () -> exec(
                            "INSERT INTO app_user (email, last_name, first_name, program_code) VALUES (?, 'Fictif', 'A', 'MBA')",
                            email()));
            assertThatCode(() -> exec(
                            "INSERT INTO app_user (email, last_name, first_name, program_code) VALUES (?, 'Fictif', 'A', 'MAALSI')",
                            email()))
                    .doesNotThrowAnyException();
        }

        @Test
        void unCompteDesactiveGardeSaDateDeDesactivation() throws SQLException {
            UUID user = user("ACTIF", FAKE_HASH);
            assertRejected(CHECK_VIOLATION, () -> exec("UPDATE app_user SET status = 'DESACTIVE' WHERE id = ?", user));
            assertThatCode(() -> exec(
                            "UPDATE app_user SET status = 'DESACTIVE', deactivated_at = now(), deactivated_by = ? WHERE id = ?",
                            user("ACTIF", FAKE_HASH),
                            user))
                    .doesNotThrowAnyException();
        }
    }

    @Nested
    class Entites {

        @Test
        void d100LEntiteDUnCompteEstFacultative() throws SQLException {
            UUID user = user("ACTIF", FAKE_HASH);
            assertThat(queryString("SELECT entity_code FROM app_user WHERE id = ?", user))
                    .isNull();
            assertThatCode(() -> exec("UPDATE app_user SET entity_code = 'DIGITAL' WHERE id = ?", user))
                    .doesNotThrowAnyException();
        }

        @Test
        void d100UneEntiteAbsenteDeLaListeEstRefusee() throws SQLException {
            UUID user = user("ACTIF", FAKE_HASH);
            assertRejected(
                    FOREIGN_KEY_VIOLATION,
                    () -> exec("UPDATE app_user SET entity_code = 'INCONNUE' WHERE id = ?", user));
        }

        @Test
        void laListeContientDesEntitesToutesActives() throws SQLException {
            assertThat(queryStrings("SELECT code FROM entity WHERE active ORDER BY code"))
                    .containsExactly("DIGITAL", "DONNEES", "RELATION_CLIENT", "RESSOURCES_HUMAINES", "RISQUES");
            assertThat(queryString("SELECT count(*) FROM entity WHERE NOT active"))
                    .isEqualTo("0");
        }

        @ParameterizedTest
        @ValueSource(strings = {"digital", "Direction du digital", "1DIGITAL", "RELATION-CLIENT", ""})
        void unCodeDEntiteMalFormeEstRefuse(String code) {
            assertRejected(CHECK_VIOLATION, () -> exec("INSERT INTO entity (code, label) VALUES (?, 'Fictive')", code));
        }

        @Test
        void leServiceLitLaListeSansPouvoirLaModifier() throws SQLException {
            try (Connection app = db.asApplication()) {
                exec(app, "SELECT code, label, active FROM entity");
                assertRejected(
                        INSUFFICIENT_PRIVILEGE,
                        () -> exec(app, "INSERT INTO entity (code, label) VALUES ('INTRUSE', 'Intruse')"));
                assertRejected(INSUFFICIENT_PRIVILEGE, () -> exec(app, "UPDATE entity SET active = false"));
                assertRejected(INSUFFICIENT_PRIVILEGE, () -> exec(app, "DELETE FROM entity"));
            }
        }
    }

    @Nested
    class Roles {

        @Test
        void unRoleEnVigueurNeSAttribueQuUneFoisMaisPeutEtreRendu() throws SQLException {
            UUID user = user("ACTIF", FAKE_HASH);
            UUID admin = user("ACTIF", FAKE_HASH);
            UUID grant = queryUuid(
                    "INSERT INTO user_role (user_id, role_code, granted_by) VALUES (?, 'TUTEUR', ?) RETURNING id",
                    user,
                    admin);
            assertRejected(
                    UNIQUE_VIOLATION,
                    () -> exec(
                            "INSERT INTO user_role (user_id, role_code, granted_by) VALUES (?, 'TUTEUR', ?)",
                            user,
                            admin));
            exec("UPDATE user_role SET revoked_at = now(), revoked_by = ? WHERE id = ?", admin, grant);
            assertThatCode(() -> exec(
                            "INSERT INTO user_role (user_id, role_code, granted_by) VALUES (?, 'TUTEUR', ?)",
                            user,
                            admin))
                    .doesNotThrowAnyException();
        }

        @Test
        void unRoleInconnuEstRefuse() throws SQLException {
            UUID user = user("ACTIF", FAKE_HASH);
            assertRejected(
                    FOREIGN_KEY_VIOLATION,
                    () -> exec("INSERT INTO user_role (user_id, role_code) VALUES (?, 'VALIDATEUR')", user));
        }

        @Test
        void rg20UnRetraitDeRolePorteSonAuteur() throws SQLException {
            UUID user = user("ACTIF", FAKE_HASH);
            UUID grant =
                    queryUuid("INSERT INTO user_role (user_id, role_code) VALUES (?, 'EXPERT') RETURNING id", user);
            assertRejected(CHECK_VIOLATION, () -> exec("UPDATE user_role SET revoked_at = now() WHERE id = ?", grant));
        }
    }

    @Nested
    class Jetons {

        @Test
        void rg21UnSeulJetonValableParCompteEtParParcours() throws SQLException {
            UUID user = user("INVITE", null);
            UUID first = token(user, "INVITATION");
            assertRejected(UNIQUE_VIOLATION, () -> token(user, "INVITATION"));
            assertThatCode(() -> token(user, "REINITIALISATION")).doesNotThrowAnyException();
            exec("UPDATE one_time_token SET revoked_at = now() WHERE id = ?", first);
            assertThatCode(() -> token(user, "INVITATION")).doesNotThrowAnyException();
        }

        @ParameterizedTest
        @ValueSource(strings = {"jeton-en-clair", "ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789"})
        void seulUnSha256HexadecimalEstStocke(String value) throws SQLException {
            UUID user = user("INVITE", null);
            assertRejected(CHECK_VIOLATION, () -> exec("""
                    INSERT INTO one_time_token (user_id, type, token_hash, expires_at)
                    VALUES (?, 'INVITATION', ?, now() + interval '1 day')""", user, value));
        }
    }

    @Nested
    class Tutorat {

        @Test
        void d071UnSeulTuteurActifParAlternant() throws SQLException {
            UUID apprentice = user("ACTIF", FAKE_HASH);
            UUID admin = user("ACTIF", FAKE_HASH);
            UUID tutorship = tutor(user("ACTIF", FAKE_HASH), apprentice, admin);
            assertRejected(UNIQUE_VIOLATION, () -> tutor(user("ACTIF", FAKE_HASH), apprentice, admin));
            // Changer de tuteur : d'abord clore la relation en place, puis rattacher le nouveau (RG-26).
            exec("UPDATE tutorship SET end_at = now(), closed_by = ? WHERE id = ?", admin, tutorship);
            assertThatCode(() -> tutor(user("ACTIF", FAKE_HASH), apprentice, admin))
                    .doesNotThrowAnyException();
        }

        @Test
        void unTuteurPeutSuivrePlusieursAlternants() throws SQLException {
            UUID tutor = user("ACTIF", FAKE_HASH);
            UUID admin = user("ACTIF", FAKE_HASH);
            tutor(tutor, user("ACTIF", FAKE_HASH), admin);
            assertThatCode(() -> tutor(tutor, user("ACTIF", FAKE_HASH), admin)).doesNotThrowAnyException();
        }

        @Test
        void personneNEstSonPropreTuteur() throws SQLException {
            UUID someone = user("ACTIF", FAKE_HASH);
            assertRejected(CHECK_VIOLATION, () -> tutor(someone, someone, user("ACTIF", FAKE_HASH)));
        }

        @Test
        void uneFinDeTutoratPorteSonAuteur() throws SQLException {
            UUID tutorship = tutor(user("ACTIF", FAKE_HASH), user("ACTIF", FAKE_HASH), user("ACTIF", FAKE_HASH));
            assertRejected(CHECK_VIOLATION, () -> exec("UPDATE tutorship SET end_at = now() WHERE id = ?", tutorship));
        }
    }

    // ============================================================== droits du compte applicatif (RG-19)

    @Nested
    class CompteApplicatif {

        @Test
        void rg19LeServiceNeSupprimeNiCompteNiRoleNiTutorat() throws SQLException {
            UUID user = user("ACTIF", FAKE_HASH);
            try (Connection app = db.asApplication()) {
                for (String table : List.of("app_user", "user_role", "tutorship", "role", "oauth2_registered_client")) {
                    assertRejected(INSUFFICIENT_PRIVILEGE, () -> exec(app, "DELETE FROM " + table));
                }
                assertRejected(INSUFFICIENT_PRIVILEGE, () -> exec(app, "TRUNCATE app_user CASCADE"));
            }
            assertThat(queryString("SELECT status FROM app_user WHERE id = ?", user))
                    .isEqualTo("ACTIF");
        }

        @Test
        void leServicePurgeSesJetonsEtSesAutorisations() throws SQLException {
            UUID user = user("INVITE", null);
            token(user, "INVITATION");
            try (Connection app = db.asApplication()) {
                exec(app, "DELETE FROM one_time_token WHERE user_id = ?", user);
                exec(app, "DELETE FROM oauth2_authorization WHERE principal_name = 'inexistant'");
                exec(app, "DELETE FROM oauth2_authorization_consent WHERE principal_name = 'inexistant'");
            }
            assertThat(queryString("SELECT count(*) FROM one_time_token WHERE user_id = ?", user))
                    .isEqualTo("0");
        }

        @Test
        void leServiceCreeEtDesactiveDesComptes() throws SQLException {
            try (Connection app = db.asApplication()) {
                UUID user = queryUuid(app, """
                        INSERT INTO app_user (email, last_name, first_name) VALUES (?, 'Fictif', 'Dominique')
                        RETURNING id""", email());
                exec(app, "INSERT INTO user_role (user_id, role_code) VALUES (?, 'PORTEUR')", user);
                exec(app, "UPDATE app_user SET status = 'DESACTIVE', deactivated_at = now() WHERE id = ?", user);
            }
        }

        @Test
        void leServiceNeModifieNiLesRolesNiLeSchema() throws SQLException {
            try (Connection app = db.asApplication()) {
                assertRejected(
                        INSUFFICIENT_PRIVILEGE,
                        () -> exec(app, "INSERT INTO role (code, label) VALUES ('SUPER_ADMIN', 'Super')"));
                assertRejected(INSUFFICIENT_PRIVILEGE, () -> exec(app, "UPDATE role SET label = 'x'"));
                assertRejected(INSUFFICIENT_PRIVILEGE, () -> exec(app, "CREATE TABLE intrusion (id int)"));
                assertRejected(INSUFFICIENT_PRIVILEGE, () -> exec(app, "SELECT * FROM flyway_schema_history"));
            }
        }
    }

    // ============================================================== jeux de données fictifs

    private static String email() {
        return "compte." + UUID.randomUUID() + "@exemple.test";
    }

    private static UUID user(String status, String passwordHash) throws SQLException {
        return queryUuid("""
                INSERT INTO app_user (email, last_name, first_name, status, password_hash)
                VALUES (?, 'Fictif', 'Compte', ?, ?) RETURNING id""", email(), status, passwordHash);
    }

    private static UUID token(UUID user, String type) throws SQLException {
        byte[] random = new byte[32];
        new java.security.SecureRandom().nextBytes(random);
        return queryUuid("""
                INSERT INTO one_time_token (user_id, type, token_hash, expires_at)
                VALUES (?, ?, ?, now() + interval '1 day') RETURNING id""", user, type, HexFormat.of().formatHex(random));
    }

    private static UUID tutor(UUID tutor, UUID apprentice, UUID admin) throws SQLException {
        return queryUuid("""
                INSERT INTO tutorship (tutor_id, apprentice_id, created_by) VALUES (?, ?, ?) RETURNING id""", tutor, apprentice, admin);
    }

    // ============================================================== outils JDBC

    @FunctionalInterface
    interface SqlAction {
        void run() throws SQLException;
    }

    private static void assertRejected(String sqlState, SqlAction action) {
        assertThatThrownBy(action::run)
                .isInstanceOf(SQLException.class)
                .satisfies((ex) -> assertThat(((SQLException) ex).getSQLState())
                        .as("SQLSTATE attendu %s, message : %s", sqlState, ex.getMessage())
                        .isEqualTo(sqlState));
    }

    private static Set<String> checkValues(String constraint) throws SQLException {
        String definition =
                queryString("SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = ?", constraint);
        assertThat(definition).as("contrainte %s", constraint).isNotNull();
        Set<String> values = new LinkedHashSet<>();
        Matcher matcher = Pattern.compile("'([^']*)'").matcher(definition);
        while (matcher.find()) {
            values.add(matcher.group(1));
        }
        return values;
    }

    private static void exec(String sql, Object... params) throws SQLException {
        try (Connection owner = db.asOwner()) {
            exec(owner, sql, params);
        }
    }

    private static void exec(Connection connection, String sql, Object... params) throws SQLException {
        try (PreparedStatement statement = prepare(connection, sql, params)) {
            statement.execute();
        }
    }

    private static UUID queryUuid(String sql, Object... params) throws SQLException {
        try (Connection owner = db.asOwner()) {
            return queryUuid(owner, sql, params);
        }
    }

    private static UUID queryUuid(Connection connection, String sql, Object... params) throws SQLException {
        try (PreparedStatement statement = prepare(connection, sql, params);
                ResultSet rows = statement.executeQuery()) {
            rows.next();
            return rows.getObject(1, UUID.class);
        }
    }

    private static String queryString(String sql, Object... params) throws SQLException {
        try (Connection owner = db.asOwner();
                PreparedStatement statement = prepare(owner, sql, params);
                ResultSet rows = statement.executeQuery()) {
            return rows.next() ? rows.getString(1) : null;
        }
    }

    private static List<String> queryStrings(String sql) throws SQLException {
        try (Connection owner = db.asOwner();
                PreparedStatement statement = owner.prepareStatement(sql);
                ResultSet rows = statement.executeQuery()) {
            List<String> values = new ArrayList<>();
            while (rows.next()) {
                values.add(rows.getString(1));
            }
            return values;
        }
    }

    private static PreparedStatement prepare(Connection connection, String sql, Object... params) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(sql);
        for (int i = 0; i < params.length; i++) {
            statement.setObject(i + 1, params[i]);
        }
        return statement;
    }
}
