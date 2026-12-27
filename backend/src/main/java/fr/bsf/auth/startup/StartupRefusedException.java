package fr.bsf.auth.startup;

/** Le service refuse de démarrer : configuration incomplète ou fausse. Ne contient jamais la valeur d'un secret. */
public class StartupRefusedException extends RuntimeException {

    private final String action;

    StartupRefusedException(String message, String action) {
        super(message);
        this.action = action;
    }

    String action() {
        return action;
    }
}
