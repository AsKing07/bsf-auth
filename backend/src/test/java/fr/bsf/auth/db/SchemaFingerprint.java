package fr.bsf.auth.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * Empreinte lisible d'un schéma : colonnes, contraintes, index, triggers, droits du compte applicatif et données
 * de référence. Deux bases de même empreinte ont le même schéma ; une différence s'affiche ligne à ligne.
 *
 * <p>Sert à prouver le critère de BSF-53 : une base reconstruite depuis zéro est identique à une base migrée
 * pas à pas. Le nom du compte applicatif, propre à chaque base de test, est remplacé par {@code <app>}.
 */
final class SchemaFingerprint {

    private static final List<String> QUERIES = List.of(
        """
        SELECT 'colonne ' || table_name || '.' || column_name || ' ' || data_type
               || coalesce('(' || character_maximum_length || ')', '')
               || CASE WHEN is_nullable = 'NO' THEN ' NOT NULL' ELSE '' END
               || coalesce(' DEFAULT ' || column_default, '')
          FROM information_schema.columns WHERE table_schema = 'public' AND table_name <> 'flyway_schema_history'
        """,
        """
        SELECT 'contrainte ' || conrelid::regclass || '.' || conname || ' ' || pg_get_constraintdef(oid)
          FROM pg_constraint WHERE connamespace = 'public'::regnamespace
        """,
        """
        SELECT 'index ' || indexdef FROM pg_indexes
         WHERE schemaname = 'public' AND tablename <> 'flyway_schema_history'
        """,
        """
        SELECT 'trigger ' || pg_get_triggerdef(oid) FROM pg_trigger WHERE NOT tgisinternal
        """,
        """
        SELECT 'droit ' || table_name || ' ' || privilege_type FROM information_schema.role_table_grants
         WHERE grantee = ?
        """,
        """
        SELECT 'reference role ' || code || ' ' || label FROM role
        """);

    private SchemaFingerprint() {
    }

    static List<String> of(TestPostgres.Database db) throws SQLException {
        List<String> lines = new ArrayList<>();
        try (Connection owner = db.asOwner()) {
            for (String query : QUERIES) {
                try (PreparedStatement statement = owner.prepareStatement(query)) {
                    if (query.contains("?")) {
                        statement.setString(1, db.appUser());
                    }
                    try (ResultSet rows = statement.executeQuery()) {
                        while (rows.next()) {
                            lines.add(rows.getString(1).replace(db.appUser(), "<app>"));
                        }
                    }
                }
            }
        }
        lines.sort(null);
        return lines;
    }
}
