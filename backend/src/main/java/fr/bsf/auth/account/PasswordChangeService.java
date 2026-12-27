package fr.bsf.auth.account;

import fr.bsf.auth.api.ApiException;
import fr.bsf.auth.user.PasswordStore;
import fr.bsf.auth.user.UserDirectory;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Changement de mot de passe par l'utilisateur connecté (BSF-10, {@code PUT /api/v1/me/password}).
 *
 * <p>Règles : l'ancien mot de passe est exigé ; le nouveau respecte {@link PasswordPolicy} et diffère de l'ancien ; il est haché ; la date
 * du changement est conservée, et les jetons émis avant elle sont refusés par l'API de {@code bsf-auth}.
 */
public class PasswordChangeService {

    private final UserDirectory directory;
    private final PasswordStore passwords;
    private final PasswordEncoder encoder;
    private final Clock clock;

    public PasswordChangeService(
            UserDirectory directory, PasswordStore passwords, PasswordEncoder encoder, Clock clock) {
        this.directory = directory;
        this.passwords = passwords;
        this.encoder = encoder;
        this.clock = clock;
    }

    public void change(UUID userId, String currentPassword, String newPassword) {
        if (currentPassword == null || newPassword == null) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "REQUETE_INVALIDE",
                    "Le mot de passe actuel et le nouveau mot de passe sont obligatoires.");
        }
        directory
                .findById(userId)
                .filter((user) -> user.canSignIn())
                .orElseThrow(() ->
                        new ApiException(HttpStatus.UNAUTHORIZED, "NON_AUTHENTIFIE", "Authentification requise."));
        PasswordStore.Credential credential = passwords
                .find(userId)
                .orElseThrow(() ->
                        new ApiException(HttpStatus.UNAUTHORIZED, "NON_AUTHENTIFIE", "Authentification requise."));

        if (!encoder.matches(currentPassword, credential.encodedPassword())) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST, "MOT_DE_PASSE_INCORRECT", "Le mot de passe actuel est incorrect.");
        }
        if (!PasswordPolicy.accepts(newPassword)) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "MOT_DE_PASSE_NON_CONFORME",
                    "Le nouveau mot de passe doit contenir entre " + PasswordPolicy.MIN_LENGTH + " et "
                            + PasswordPolicy.MAX_LENGTH + " caractères.");
        }
        if (newPassword.equals(currentPassword)) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "MOT_DE_PASSE_NON_CONFORME",
                    "Le nouveau mot de passe doit être différent de l'actuel.");
        }
        passwords.replace(userId, encoder.encode(newPassword), Instant.now(clock));
    }
}
