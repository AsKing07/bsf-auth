package fr.bsf.auth.startup;

import java.sql.SQLException;
import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/** L'erreur de démarrage la plus courante sur un poste : la base n'est pas lancée, ou refuse le mot de passe. */
class DatabaseUnreachableAnalyzer extends AbstractFailureAnalyzer<SQLException> {

    @Override
    protected FailureAnalysis analyze(Throwable rootFailure, SQLException cause) {
        String state = cause.getSQLState() == null ? "" : cause.getSQLState();
        // 08 : connexion impossible. 28 : compte ou mot de passe refusé (classes d'erreur de la norme SQL).
        if (state.startsWith("08")) {
            return new FailureAnalysis(
                    "PostgreSQL ne répond pas à l'adresse DB_URL.",
                    "Démarrer la base avec « docker compose up -d --wait » à la racine du dépôt, puis relancer.",
                    cause);
        }
        if (state.startsWith("28")) {
            return new FailureAnalysis(
                    "PostgreSQL refuse un des deux comptes de bsf-auth (DB_USER ou DB_MIGRATION_USER).",
                    "Vérifier DB_PASSWORD et DB_MIGRATION_PASSWORD dans le fichier .env. S'ils ont changé depuis la "
                            + "création de la base, la remettre à zéro : README, section « Environnement local ».",
                    cause);
        }
        return null;
    }
}
