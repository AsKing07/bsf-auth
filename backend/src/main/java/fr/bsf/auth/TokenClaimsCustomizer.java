package fr.bsf.auth;

import fr.bsf.auth.user.BsfUser;
import fr.bsf.auth.user.UserDirectory;

import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;

/**
 * Forme des jetons fixée par le contrat (BSF-11, {@code bsf-contracts/auth/openapi.yaml}) :
 * dans le jeton d'accès <strong>et</strong> dans l'{@code id_token} (D-043) —
 * <ul>
 *   <li>{@code sub} = UUID v4 de l'utilisateur, jamais son adresse de connexion (RG-23) ;</li>
 *   <li>{@code email} ;</li>
 *   <li>{@code roles}, codes sans préfixe {@code ROLE_}.</li>
 * </ul>
 */
public class TokenClaimsCustomizer implements OAuth2TokenCustomizer<JwtEncodingContext> {

    private static final OAuth2TokenType ID_TOKEN = new OAuth2TokenType(OidcParameterNames.ID_TOKEN);

    private final UserDirectory directory;

    public TokenClaimsCustomizer(UserDirectory directory) {
        this.directory = directory;
    }

    @Override
    public void customize(JwtEncodingContext context) {
        OAuth2TokenType type = context.getTokenType();
        if (!OAuth2TokenType.ACCESS_TOKEN.equals(type) && !ID_TOKEN.equals(type)) {
            return;
        }
        String login = context.getPrincipal().getName();
        BsfUser user = directory.findByEmail(login)
            .orElseThrow(() -> new IllegalStateException("Jeton demandé pour un compte inconnu de l'annuaire"));
        context.getClaims()
            .subject(user.id().toString())
            .claim("email", user.email())
            .claim("roles", user.roles());
    }
}
