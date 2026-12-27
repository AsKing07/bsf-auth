package fr.bsf.auth.startup;

import fr.bsf.auth.user.AccountStatus;
import fr.bsf.auth.user.BsfUser;
import java.util.List;
import java.util.UUID;

/**
 * Comptes de développement, <strong>fictifs</strong> : mêmes UUID, noms et adresses que les exemples du contrat
 * ({@code bsf-contracts/auth/openapi.yaml}). Un jeton émis ici correspond donc aux réponses du serveur bouchon.
 *
 * <p>Créés au démarrage seulement si {@code BSF_DEV_PASSWORD} est renseigné (D-104) : jamais par une migration,
 * et jamais sur un environnement où cette variable est vide.
 */
public final class DevAccounts {

    public static final UUID ALICE = UUID.fromString("0b6f1c2a-4d3e-4f5a-8b6c-7d8e9f0a1b2c");
    public static final UUID HUGO = UUID.fromString("7c3a8d9b-1e0f-4a2b-9c4d-4e5f6a7b8c9d");
    public static final UUID BRUNO = UUID.fromString("1c7a2d3b-5e4f-4a6b-9c7d-8e9f0a1b2c3d");
    public static final UUID CLAIRE = UUID.fromString("2d8b3e4c-6f5a-4b7c-8d9e-9f0a1b2c3d4e");
    public static final UUID DAVID = UUID.fromString("3e9c4f5d-7a6b-4c8d-9e0f-0a1b2c3d4e5f");
    public static final UUID FANNY = UUID.fromString("5a1e6b7f-9c8d-4e0f-9a2b-2c3d4e5f6a7b");

    static final List<BsfUser> ALL = List.of(
            new BsfUser(
                    ALICE,
                    "alice.martin@exemple.test",
                    "Alice",
                    "Martin",
                    List.of("ALTERNANT"),
                    "M2I",
                    "2025-2027",
                    AccountStatus.ACTIF),
            new BsfUser(
                    HUGO,
                    "hugo.nguyen@exemple.test",
                    "Hugo",
                    "Nguyen",
                    List.of("ALTERNANT"),
                    "M2I",
                    "2025-2027",
                    AccountStatus.ACTIF),
            new BsfUser(
                    BRUNO,
                    "bruno.petit@exemple.test",
                    "Bruno",
                    "Petit",
                    List.of("ALTERNANT"),
                    "MAALSI",
                    "2025-2027",
                    AccountStatus.DESACTIVE),
            new BsfUser(
                    CLAIRE,
                    "claire.durand@exemple.test",
                    "Claire",
                    "Durand",
                    List.of("TUTEUR"),
                    null,
                    null,
                    AccountStatus.ACTIF),
            new BsfUser(
                    DAVID,
                    "david.leroy@exemple.test",
                    "David",
                    "Leroy",
                    List.of("REFERENT_M2I"),
                    null,
                    null,
                    AccountStatus.ACTIF),
            new BsfUser(
                    FANNY,
                    "fanny.moreau@exemple.test",
                    "Fanny",
                    "Moreau",
                    List.of("RESPONSABLE_PEDAGOGIQUE", "PORTEUR"),
                    null,
                    null,
                    AccountStatus.ACTIF));

    private DevAccounts() {}
}
