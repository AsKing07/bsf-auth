package fr.bsf.auth.login;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;

/**
 * Échec de connexion : {@code /login?desactive} pour un compte qui ne peut pas se connecter (mot de passe
 * correct), {@code /login?error} pour tout le reste — adresse inconnue et mot de passe faux donnent
 * exactement la même réponse. L'adresse saisie est gardée en session pour la réafficher.
 */
public class LoginFailureHandler implements AuthenticationFailureHandler {

    static final String LAST_USERNAME = "bsf.login.lastUsername";
    private static final int MAX_EMAIL_LENGTH = 254;

    @Override
    public void onAuthenticationFailure(
            HttpServletRequest request, HttpServletResponse response, AuthenticationException exception)
            throws IOException {
        if (exception instanceof DisabledException) {
            response.sendRedirect(request.getContextPath() + "/login?desactive");
            return;
        }
        String username = request.getParameter("username");
        if (username != null && username.length() <= MAX_EMAIL_LENGTH) {
            request.getSession().setAttribute(LAST_USERNAME, username);
        }
        response.sendRedirect(request.getContextPath() + "/login?error");
    }
}
