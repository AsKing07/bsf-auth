package fr.bsf.auth.user;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Annuaire lu dans la base (tables {@code app_user} et {@code user_role}). Seuls les rôles en vigueur sont lus. */
public class JdbcUserDirectory implements UserDirectory {

    private static final String SELECT = """
        SELECT u.id, u.email, u.first_name, u.last_name, u.program_code, u.cohort, u.status,
               ARRAY(SELECT r.role_code FROM user_role r
                      WHERE r.user_id = u.id AND r.revoked_at IS NULL ORDER BY r.role_code) AS roles
          FROM app_user u
        """;

    private final JdbcClient jdbc;

    public JdbcUserDirectory(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<BsfUser> findByEmail(String email) {
        if (email == null) {
            return Optional.empty();
        }
        return jdbc.sql(SELECT + " WHERE lower(u.email) = lower(:email)")
                .param("email", email.trim())
                .query(JdbcUserDirectory::toUser)
                .optional();
    }

    @Override
    public Optional<BsfUser> findById(UUID id) {
        return jdbc.sql(SELECT + " WHERE u.id = :id")
                .param("id", id)
                .query(JdbcUserDirectory::toUser)
                .optional();
    }

    private static BsfUser toUser(ResultSet row, int rowNumber) throws SQLException {
        return new BsfUser(
                row.getObject("id", UUID.class),
                row.getString("email"),
                row.getString("first_name"),
                row.getString("last_name"),
                List.of((String[]) row.getArray("roles").getArray()),
                row.getString("program_code"),
                row.getString("cohort"),
                AccountStatus.valueOf(row.getString("status")));
    }
}
