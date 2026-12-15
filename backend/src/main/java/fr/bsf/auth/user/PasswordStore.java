package fr.bsf.auth.user;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Mots de passe <strong>hachés</strong> des comptes, et date de leur dernier changement.
 *
 * <p>En mémoire tant que la base n'existe pas (BSF-53 : colonnes {@code password_hash} et
 * {@code password_changed_at} de {@code app_user}). Aucun mot de passe en clair n'y entre jamais.
 */
public class PasswordStore {

    /** @param changedAt {@code null} tant que le mot de passe initial n'a jamais été changé */
    public record Credential(String encodedPassword, Instant changedAt) { }

    private final Map<UUID, Credential> credentials = new ConcurrentHashMap<>();

    public Optional<Credential> find(UUID userId) {
        return Optional.ofNullable(credentials.get(userId));
    }

    public void initialize(UUID userId, String encodedPassword) {
        credentials.putIfAbsent(userId, new Credential(encodedPassword, null));
    }

    public void replace(UUID userId, String encodedPassword, Instant changedAt) {
        credentials.put(userId, new Credential(encodedPassword, changedAt));
    }
}
