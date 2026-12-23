-- BSF-53 — Droits du compte applicatif (moindre privilège, RG-19).
--
-- Deux comptes PostgreSQL :
--   - le compte de MIGRATION (DB_MIGRATION_USER) possède les tables et exécute Flyway ;
--   - le compte APPLICATIF (DB_USER, placeholder ${appRole}) est celui du service : il lit, insère et met à jour.
-- Le compte applicatif est créé hors des migrations (environnement local : BSF-52 ; hébergement : ADR-006),
-- parce que créer un compte demande un mot de passe, et qu'aucun secret n'entre dans le dépôt (D-038).
-- Si ce compte n'existe pas, cette migration échoue : c'est voulu, une erreur de configuration doit se voir.
--
-- Suppressions : AUCUNE sur les comptes, les rôles et le tutorat (RG-19 : on désactive, on date une fin).
-- Seules exceptions : les jetons à usage unique (purge des jetons expirés, DATA_MODEL.md §3.2) et les
-- autorisations OAuth2, que Spring Authorization Server supprime lui-même quand il les invalide.

GRANT USAGE ON SCHEMA public TO ${appRole};

GRANT SELECT, INSERT, UPDATE ON ALL TABLES IN SCHEMA public TO ${appRole};
REVOKE DELETE, TRUNCATE ON ALL TABLES IN SCHEMA public FROM ${appRole};

-- Catalogue des rôles : lecture seule.
REVOKE INSERT, UPDATE ON role FROM ${appRole};
-- Les seules suppressions permises.
GRANT DELETE ON one_time_token, oauth2_authorization, oauth2_authorization_consent TO ${appRole};
-- Table de suivi de Flyway : le service n'a pas à la lire ni à l'écrire.
REVOKE ALL ON ${flyway:table} FROM ${appRole};

-- Les tables des prochaines migrations recevront les mêmes droits de base, sans DELETE.
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT, INSERT, UPDATE ON TABLES TO ${appRole};
