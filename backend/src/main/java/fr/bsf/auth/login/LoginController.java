package fr.bsf.auth.login;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.security.web.savedrequest.SavedRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Page de connexion commune (D-040), maquette BSF-30. Trois états :
 * <ul>
 *   <li>normal, avec l'encadré « redirigé depuis … » quand on arrive d'un produit par le flux OIDC ;</li>
 *   <li>{@code ?error} : identifiants invalides, message neutre ;</li>
 *   <li>{@code ?desactive} : « Accès impossible », seulement après un mot de passe correct
 *       (voir {@code SecurityConfig#authenticationProvider}).</li>
 * </ul>
 */
@Controller
public class LoginController {

    private final RegisteredClientRepository clients;
    private final RequestCache requestCache = new HttpSessionRequestCache();

    public LoginController(RegisteredClientRepository clients) {
        this.clients = clients;
    }

    @GetMapping("/login")
    public String login(
            @RequestParam(name = "error", required = false) String error,
            @RequestParam(name = "desactive", required = false) String disabled,
            HttpServletRequest request,
            HttpServletResponse response,
            Model model) {
        model.addAttribute("error", error != null);
        model.addAttribute("disabled", disabled != null);
        model.addAttribute("username", error != null ? lastUsername(request) : null);
        model.addAttribute("clientName", clientName(request, response));
        return "login";
    }

    /** L'adresse saisie avant l'échec, pour ne pas la faire retaper. Lue une seule fois. */
    private static String lastUsername(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null) {
            return null;
        }
        Object value = session.getAttribute(LoginFailureHandler.LAST_USERNAME);
        session.removeAttribute(LoginFailureHandler.LAST_USERNAME);
        return value instanceof String username ? username : null;
    }

    /** Nom du produit d'où vient l'utilisateur : le client de la requête /oauth2/authorize mémorisée. */
    private String clientName(HttpServletRequest request, HttpServletResponse response) {
        SavedRequest saved = requestCache.getRequest(request, response);
        if (saved == null) {
            return null;
        }
        String[] clientIds = saved.getParameterValues("client_id");
        if (clientIds == null || clientIds.length != 1) {
            return null;
        }
        RegisteredClient client = clients.findByClientId(clientIds[0]);
        return client != null ? client.getClientName() : null;
    }
}
