package fr.bsf.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Supprime les autorisations OAuth2 dont tous les jetons ont expiré depuis plus d'un jour. Spring Authorization
 * Server n'efface pas lui-même cette table : elle garderait sans fin des jetons et des traces de connexion.
 */
public class ExpiredAuthorizationsPurge {

    private static final Logger LOG = LoggerFactory.getLogger(ExpiredAuthorizationsPurge.class);

    private final JdbcClient jdbc;

    public ExpiredAuthorizationsPurge(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT1H")
    public int purge() {
        // GREATEST ignore les colonnes vides ; une ligne sans aucune date est gardée.
        int deleted = jdbc.sql("""
                DELETE FROM oauth2_authorization
                 WHERE GREATEST(authorization_code_expires_at, access_token_expires_at, oidc_id_token_expires_at,
                                refresh_token_expires_at) < now() - interval '1 day'""")
            .update();
        if (deleted > 0) {
            LOG.info("{} autorisation(s) expirée(s) supprimée(s).", deleted);
        }
        return deleted;
    }
}
