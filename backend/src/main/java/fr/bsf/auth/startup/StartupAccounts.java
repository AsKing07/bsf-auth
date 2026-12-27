package fr.bsf.auth.startup;

import fr.bsf.auth.account.PasswordPolicy;
import fr.bsf.auth.user.AccountStatus;
import fr.bsf.auth.user.BsfUser;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Comptes créés au démarrage, après les migrations et <strong>avant</strong> que le service accepte une requête :
 * <ol>
 *   <li>les comptes fictifs de développement, si {@code BSF_DEV_PASSWORD} est renseigné (D-104) ;</li>
 *   <li>le premier administrateur, si la base n'en a aucun d'actif (D-045). Sans ses deux variables, le service
 *       refuse de démarrer (D-097) : personne ne pourrait créer de compte.</li>
 * </ol>
 * Un compte qui existe déjà n'est jamais modifié : ni son mot de passe, ni ses rôles, ni son état.
 */
@Component
class StartupAccounts implements SmartInitializingSingleton {

    private static final Logger LOG = LoggerFactory.getLogger(StartupAccounts.class);

    /** Même forme que la contrainte app_user_email_format de la base. */
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");

    private static final int MAX_EMAIL_LENGTH = 254;

    private final AccountWriter accounts;
    private final TransactionTemplate transaction;
    private final PasswordEncoder encoder;
    private final String devPassword;
    private final String adminEmail;
    private final String adminPassword;

    StartupAccounts(
            JdbcClient jdbc,
            TransactionTemplate transaction,
            PasswordEncoder encoder,
            @Value("${bsf.dev.password}") String devPassword,
            @Value("${bsf.admin.initial-email}") String adminEmail,
            @Value("${bsf.admin.initial-password}") String adminPassword) {
        this.accounts = new AccountWriter(jdbc);
        this.transaction = transaction;
        this.encoder = encoder;
        this.devPassword = devPassword;
        this.adminEmail = adminEmail.trim();
        this.adminPassword = adminPassword;
    }

    @Override
    public void afterSingletonsInstantiated() {
        transaction.executeWithoutResult((status) -> {
            createDevAccounts();
            createFirstAdministrator();
        });
    }

    private void createDevAccounts() {
        if (devPassword.isBlank()) {
            return;
        }
        String encoded = encoder.encode(devPassword);
        long created = DevAccounts.ALL.stream()
                .filter((user) -> accounts.createIfAbsent(user, encoded, false))
                .count();
        LOG.warn(
                "BSF_DEV_PASSWORD est renseigné : {} compte(s) fictif(s) créé(s), {} déjà en base. "
                        + "À laisser vide hors du développement.",
                created,
                DevAccounts.ALL.size() - created);
    }

    private void createFirstAdministrator() {
        if (accounts.hasActiveAdministrator()) {
            return;
        }
        if (adminEmail.isEmpty() || adminPassword.isBlank()) {
            throw new StartupRefusedException(
                    "La base ne contient aucun administrateur actif, et ADMIN_INITIAL_EMAIL "
                            + "ou ADMIN_INITIAL_PASSWORD est vide.",
                    "Renseigner les deux variables dans le fichier .env, puis relancer.");
        }
        if (adminEmail.length() > MAX_EMAIL_LENGTH || !EMAIL.matcher(adminEmail).matches()) {
            throw new StartupRefusedException(
                    "ADMIN_INITIAL_EMAIL n'est pas une adresse e-mail valide.",
                    "Corriger cette variable dans le fichier .env, puis relancer.");
        }
        if (!PasswordPolicy.accepts(adminPassword)) {
            throw new StartupRefusedException(
                    "ADMIN_INITIAL_PASSWORD doit contenir entre " + PasswordPolicy.MIN_LENGTH + " et "
                            + PasswordPolicy.MAX_LENGTH + " caractères.",
                    "Choisir un autre mot de passe dans le fichier .env, puis relancer.");
        }
        BsfUser admin = new BsfUser(
                UUID.randomUUID(),
                adminEmail,
                "Premier",
                "Administrateur",
                List.of("ADMINISTRATEUR"),
                null,
                null,
                AccountStatus.ACTIF);
        // Changement de mot de passe obligatoire à la première connexion : enregistré ici, appliqué par BSF-72.
        if (!accounts.createIfAbsent(admin, encoder.encode(adminPassword), true)) {
            throw new StartupRefusedException(
                    "ADMIN_INITIAL_EMAIL est déjà l'adresse d'un compte qui n'est pas un " + "administrateur actif.",
                    "Choisir une autre adresse dans le fichier .env, puis relancer.");
        }
        LOG.info("Premier administrateur créé (D-045).");
    }
}
