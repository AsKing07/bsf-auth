package fr.bsf.auth.api;

import fr.bsf.auth.user.PasswordStore;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Refuse, sur l'API de {@code bsf-auth}, un jeton émis <strong>avant</strong> le dernier changement de
 * mot de passe de son titulaire. {@code iat} est à la seconde : la comparaison se fait à la seconde.
 *
 * <p>Limite : les autres produits valident les jetons hors ligne (D-019) et ne voient pas ce changement ;
 * pour eux, un ancien jeton reste valable jusqu'à son expiration (durée de vie : ADR-003).
 */
public class IssuedAfterPasswordChangeValidator implements OAuth2TokenValidator<Jwt> {

    private static final OAuth2Error REVOKED =
            new OAuth2Error("invalid_token", "Jeton émis avant le dernier changement de mot de passe", null);

    private final PasswordStore passwords;

    public IssuedAfterPasswordChangeValidator(PasswordStore passwords) {
        this.passwords = passwords;
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        UUID userId;
        try {
            userId = UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException ex) {
            return OAuth2TokenValidatorResult.failure(REVOKED);
        }
        Instant changedAt =
                passwords.find(userId).map(PasswordStore.Credential::changedAt).orElse(null);
        Instant issuedAt = jwt.getIssuedAt();
        if (changedAt != null && (issuedAt == null || issuedAt.isBefore(changedAt.truncatedTo(ChronoUnit.SECONDS)))) {
            return OAuth2TokenValidatorResult.failure(REVOKED);
        }
        return OAuth2TokenValidatorResult.success();
    }
}
