package fr.bsf.auth.user;

import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

/**
 * Relie l'annuaire à Spring Security. On se connecte avec son <strong>adresse e-mail</strong>.
 *
 * <p>Un compte qui n'est pas {@code ACTIF}, ou qui n'a pas encore de mot de passe, est marqué
 * désactivé : Spring Security refuse alors la connexion, et aucun jeton n'est émis.
 */
public class BsfUserDetailsService implements UserDetailsService {

    private final UserDirectory directory;
    private final PasswordStore passwords;

    public BsfUserDetailsService(UserDirectory directory, PasswordStore passwords) {
        this.directory = directory;
        this.passwords = passwords;
    }

    @Override
    public UserDetails loadUserByUsername(String email) {
        BsfUser user = directory.findByEmail(email)
            .orElseThrow(() -> new UsernameNotFoundException("compte inconnu"));
        String encoded = passwords.find(user.id()).map(PasswordStore.Credential::encodedPassword).orElse(null);
        return User.withUsername(user.email())
            // Sans mot de passe (compte invité), une valeur qu'aucun encodeur n'acceptera.
            .password(encoded != null ? encoded : "{noop}" + java.util.UUID.randomUUID())
            .roles(user.roles().toArray(String[]::new))
            .disabled(!user.canSignIn() || encoded == null)
            .build();
    }
}
