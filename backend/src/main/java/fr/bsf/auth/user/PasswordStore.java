package fr.bsf.auth.user;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Mots de passe <strong>hachés</strong> des comptes, et date de leur dernier changement
 * ({@code app_user.password_hash} et {@code password_changed_at}). Aucun mot de passe en clair n'y entre jamais.
 */
public class PasswordStore {

    /** @param changedAt {@code null} tant que le mot de passe initial n'a jamais été changé */
    public record Credential(String encodedPassword, Instant changedAt) {
        @Override
        public String toString() {
            return "Credential[***]";
        }
    }

    private final JdbcClient jdbc;

    public PasswordStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Vide si le compte n'existe pas ou n'a pas encore de mot de passe (compte invité). */
    public Optional<Credential> find(UUID userId) {
        return jdbc.sql("""
                SELECT password_hash, password_changed_at FROM app_user
                 WHERE id = :id AND password_hash IS NOT NULL""")
                .param("id", userId)
                .query((row, rowNumber) -> {
                    OffsetDateTime changedAt = row.getObject("password_changed_at", OffsetDateTime.class);
                    return new Credential(
                            row.getString("password_hash"), changedAt == null ? null : changedAt.toInstant());
                })
                .optional();
    }

    /** Remplace le mot de passe. L'obligation de le changer, s'il y en avait une, est alors remplie. */
    public void replace(UUID userId, String encodedPassword, Instant changedAt) {
        int updated = jdbc.sql("""
                UPDATE app_user
                   SET password_hash = :hash, password_changed_at = :changedAt, must_change_password = false
                 WHERE id = :id""")
                .param("hash", encodedPassword)
                .param("changedAt", changedAt.atOffset(ZoneOffset.UTC))
                .param("id", userId)
                .update();
        if (updated != 1) {
            throw new IllegalStateException("Changement de mot de passe d'un compte inexistant");
        }
    }
}
