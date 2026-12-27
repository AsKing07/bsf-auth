package fr.bsf.auth.startup;

import fr.bsf.auth.user.AccountStatus;
import fr.bsf.auth.user.BsfUser;
import java.util.List;
import java.util.UUID;

/**
 * Comptes de développement, <strong>fictifs</strong>. Les six premiers ont les mêmes UUID, noms et adresses que les
 * exemples du contrat ({@code bsf-contracts/auth/openapi.yaml}). Les six autres complètent les rôles et les équipes, pour
 * essayer tout le parcours du Portail : mêmes UUID que ses données fictives (D-110).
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

    public static final UUID EMILIE = UUID.fromString("6b2f7c8a-0d9e-4f1a-8b3c-3d4e5f6a7b8c");
    public static final UUID GABRIEL = UUID.fromString("8d4b9e0c-2f1a-4b3c-9d5e-5f6a7b8c9d0e");
    public static final UUID LEO = UUID.fromString("9e5c0f1d-3a2b-4c4d-8e6f-6a7b8c9d0e1f");
    public static final UUID JULES = UUID.fromString("a06d1a2e-4b3c-4d5e-9f7a-7b8c9d0e1f2a");
    public static final UUID INES = UUID.fromString("b17e2b3f-5c4d-4e6f-8a8b-8c9d0e1f2a3b");
    public static final UUID KARIM = UUID.fromString("c28f3c4a-6d5e-4f7a-9b9c-9d0e1f2a3b4c");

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
                    AccountStatus.ACTIF),
            new BsfUser(
                    EMILIE,
                    "emilie.robert@exemple.test",
                    "Émilie",
                    "Robert",
                    List.of("PORTEUR"),
                    null,
                    null,
                    AccountStatus.ACTIF),
            new BsfUser(
                    GABRIEL,
                    "gabriel.simon@exemple.test",
                    "Gabriel",
                    "Simon",
                    List.of("REFERENT_MAALSI"),
                    null,
                    null,
                    AccountStatus.ACTIF),
            new BsfUser(
                    LEO,
                    "leo.garnier@exemple.test",
                    "Léo",
                    "Garnier",
                    List.of("EXPERT"),
                    null,
                    null,
                    AccountStatus.ACTIF),
            new BsfUser(
                    JULES,
                    "jules.michel@exemple.test",
                    "Jules",
                    "Michel",
                    List.of("ALTERNANT"),
                    "M2I",
                    "2025-2027",
                    AccountStatus.ACTIF),
            new BsfUser(
                    INES,
                    "ines.laurent@exemple.test",
                    "Inès",
                    "Laurent",
                    List.of("ALTERNANT"),
                    "MAALSI",
                    "2025-2027",
                    AccountStatus.ACTIF),
            new BsfUser(
                    KARIM,
                    "karim.lefebvre@exemple.test",
                    "Karim",
                    "Lefebvre",
                    List.of("ALTERNANT"),
                    "MAALSI",
                    "2025-2027",
                    AccountStatus.ACTIF));

    private DevAccounts() {}
}
