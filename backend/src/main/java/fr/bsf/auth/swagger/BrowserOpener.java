package fr.bsf.auth.swagger;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Une fois le service prêt, donne l'adresse de la page Swagger et l'ouvre dans le navigateur. */
@Component
@ConditionalOnProperty(name = "bsf.swagger.enabled", havingValue = "true")
class BrowserOpener {

    private static final Logger LOG = LoggerFactory.getLogger(BrowserOpener.class);

    private final boolean open;

    BrowserOpener(@Value("${bsf.swagger.open-browser}") String open) {
        this.open = open.equals("true");
    }

    @EventListener
    void onReady(ApplicationReadyEvent event) {
        String port = event.getApplicationContext().getEnvironment().getProperty("local.server.port");
        String url = "http://localhost:" + port + "/";
        LOG.info("Page Swagger : {}", url);
        if (!open) {
            return;
        }
        try {
            new ProcessBuilder(command(System.getProperty("os.name"), url))
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
        } catch (IOException ex) {
            LOG.info("Le navigateur n'a pas pu s'ouvrir tout seul : ouvrir l'adresse ci-dessus.");
        }
    }

    static List<String> command(String system, String url) {
        String name = system.toLowerCase(Locale.ROOT);
        if (name.startsWith("windows")) {
            return List.of("rundll32", "url.dll,FileProtocolHandler", url);
        }
        return List.of(name.startsWith("mac") ? "open" : "xdg-open", url);
    }
}
