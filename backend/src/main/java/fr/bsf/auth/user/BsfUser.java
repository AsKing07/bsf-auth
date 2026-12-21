package fr.bsf.auth.user;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Compte connu de {@code bsf-auth}, tel que les autres produits le voient.
 *
 * @param id          UUID v4, jamais réaffecté : c'est le claim {@code sub} des jetons (RG-23)
 * @param email       identifiant de connexion et claim {@code email}
 * @param roles       codes de rôle sans préfixe (D-074), claim {@code roles}
 * @param programCode formation d'un alternant ({@code M2I}, {@code MAALSI}), {@code null} sinon (D-068)
 * @param cohort      promotion d'un alternant, {@code null} sinon
 */
public record BsfUser(
        UUID id,
        String email,
        String firstName,
        String lastName,
        List<String> roles,
        String programCode,
        String cohort,
        AccountStatus status) {

    public BsfUser {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(email, "email");
        Objects.requireNonNull(status, "status");
        roles = List.copyOf(roles);
    }

    public boolean canSignIn() {
        return status == AccountStatus.ACTIF;
    }
}
