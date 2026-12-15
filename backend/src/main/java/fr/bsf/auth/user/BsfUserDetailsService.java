package fr.bsf.auth.user;

import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

/**
 * Relie l'annuaire à Spring Security. On se connecte avec son <strong>adresse e-mail</strong>.
 *
 * <p>Un compte qui n'est pas {@code ACTIF} est marqué désactivé : Spring Security refuse alors la
 * connexion, et aucun jeton n'est émis. En développement, tous les comptes fictifs partagent un
 * même mot de passe, fourni à l'exécution et déjà haché : aucun n'est écrit dans le dépôt.
 */
public class BsfUserDetailsService implements UserDetailsService {

    private final UserDirectory directory;
    private final String encodedDevPassword;

    public BsfUserDetailsService(UserDirectory directory, String encodedDevPassword) {
        this.directory = directory;
        this.encodedDevPassword = encodedDevPassword;
    }

    @Override
    public UserDetails loadUserByUsername(String email) {
        BsfUser user = directory.findByEmail(email)
            .orElseThrow(() -> new UsernameNotFoundException("compte inconnu"));
        return User.withUsername(user.email())
            .password(encodedDevPassword)
            .roles(user.roles().toArray(String[]::new))
            .disabled(!user.canSignIn())
            .build();
    }
}
