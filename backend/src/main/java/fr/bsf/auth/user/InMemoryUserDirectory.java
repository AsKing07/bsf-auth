package fr.bsf.auth.user;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Comptes de développement, <strong>fictifs</strong> : mêmes UUID, noms et adresses que les exemples
 * du contrat ({@code bsf-contracts/auth/openapi.yaml}). Un jeton émis ici correspond donc aux
 * réponses du serveur bouchon. Remplacé par la base (BSF-53).
 */
public class InMemoryUserDirectory implements UserDirectory {

    public static final UUID ALICE = UUID.fromString("0b6f1c2a-4d3e-4f5a-8b6c-7d8e9f0a1b2c");
    public static final UUID HUGO = UUID.fromString("7c3a8d9b-1e0f-4a2b-9c4d-4e5f6a7b8c9d");
    public static final UUID BRUNO = UUID.fromString("1c7a2d3b-5e4f-4a6b-9c7d-8e9f0a1b2c3d");
    public static final UUID CLAIRE = UUID.fromString("2d8b3e4c-6f5a-4b7c-8d9e-9f0a1b2c3d4e");
    public static final UUID DAVID = UUID.fromString("3e9c4f5d-7a6b-4c8d-9e0f-0a1b2c3d4e5f");
    public static final UUID FANNY = UUID.fromString("5a1e6b7f-9c8d-4e0f-9a2b-2c3d4e5f6a7b");

    private static final List<BsfUser> DEV_USERS = List.of(
        new BsfUser(ALICE, "alice.martin@exemple.test", "Alice", "Martin",
            List.of("ALTERNANT"), "M2I", "2025-2027", AccountStatus.ACTIF),
        new BsfUser(HUGO, "hugo.nguyen@exemple.test", "Hugo", "Nguyen",
            List.of("ALTERNANT"), "M2I", "2025-2027", AccountStatus.ACTIF),
        new BsfUser(BRUNO, "bruno.petit@exemple.test", "Bruno", "Petit",
            List.of("ALTERNANT"), "MAALSI", "2025-2027", AccountStatus.DESACTIVE),
        new BsfUser(CLAIRE, "claire.durand@exemple.test", "Claire", "Durand",
            List.of("TUTEUR"), null, null, AccountStatus.ACTIF),
        new BsfUser(DAVID, "david.leroy@exemple.test", "David", "Leroy",
            List.of("REFERENT_M2I"), null, null, AccountStatus.ACTIF),
        new BsfUser(FANNY, "fanny.moreau@exemple.test", "Fanny", "Moreau",
            List.of("RESPONSABLE_PEDAGOGIQUE", "PORTEUR"), null, null, AccountStatus.ACTIF));

    private final Map<String, BsfUser> byEmail;
    private final Map<UUID, BsfUser> byId;

    public InMemoryUserDirectory() {
        this.byEmail = DEV_USERS.stream()
            .collect(Collectors.toUnmodifiableMap((u) -> normalize(u.email()), Function.identity()));
        this.byId = DEV_USERS.stream().collect(Collectors.toUnmodifiableMap(BsfUser::id, Function.identity()));
    }

    @Override
    public Optional<BsfUser> findById(UUID id) {
        return Optional.ofNullable(byId.get(id));
    }

    @Override
    public List<BsfUser> findAll() {
        return DEV_USERS;
    }

    @Override
    public Optional<BsfUser> findByEmail(String email) {
        return email == null ? Optional.empty() : Optional.ofNullable(byEmail.get(normalize(email)));
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
