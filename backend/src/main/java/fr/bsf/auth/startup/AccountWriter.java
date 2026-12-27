package fr.bsf.auth.startup;

import fr.bsf.auth.user.AccountStatus;
import fr.bsf.auth.user.BsfUser;
import java.time.Instant;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Écriture des comptes créés au démarrage. Sans auteur ({@code created_by} vide) : personne n'est encore connecté. */
class AccountWriter {

    private final JdbcClient jdbc;

    AccountWriter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Crée le compte et ses rôles, sauf si son identifiant ou son adresse existe déjà : rien n'est alors modifié.
     *
     * @return {@code true} si le compte a été créé
     */
    boolean createIfAbsent(BsfUser user, String encodedPassword, boolean mustChangePassword) {
        boolean disabled = user.status() == AccountStatus.DESACTIVE;
        int created = jdbc.sql("""
                INSERT INTO app_user (id, email, first_name, last_name, program_code, cohort, status, password_hash,
                                      must_change_password, deactivated_at)
                VALUES (:id, :email, :firstName, :lastName, :programCode, :cohort, :status, :hash,
                        :mustChange, :deactivatedAt)
                ON CONFLICT DO NOTHING""")
                .param("id", user.id())
                .param("email", user.email())
                .param("firstName", user.firstName())
                .param("lastName", user.lastName())
                .param("programCode", user.programCode())
                .param("cohort", user.cohort())
                .param("status", user.status().name())
                .param("hash", encodedPassword)
                .param("mustChange", mustChangePassword)
                .param("deactivatedAt", disabled ? Instant.now().atOffset(ZoneOffset.UTC) : null)
                .update();
        if (created == 0) {
            return false;
        }
        for (String role : user.roles()) {
            jdbc.sql("INSERT INTO user_role (user_id, role_code) VALUES (:id, :role)")
                    .param("id", user.id())
                    .param("role", role)
                    .update();
        }
        return true;
    }

    /** Un administrateur qui peut se connecter : compte actif, rôle non retiré. */
    boolean hasActiveAdministrator() {
        return jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM app_user u JOIN user_role r ON r.user_id = u.id
                     WHERE u.status = 'ACTIF' AND r.role_code = 'ADMINISTRATEUR' AND r.revoked_at IS NULL)""").query(Boolean.class).single();
    }
}
