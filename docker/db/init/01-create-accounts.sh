#!/bin/bash
# BSF-52 — Crée la base et ses deux comptes, au premier démarrage du conteneur seulement (volume vide).
#
#   - compte de MIGRATION : propriétaire de la base, utilisé par Flyway ;
#   - compte APPLICATIF : celui du service. Ses droits lui sont donnés par la migration V4, sans suppression.
#
# Aucun des deux n'est superutilisateur, comme chez un hébergeur : une migration qui demanderait trop de droits
# échoue ici, pas au déploiement. Aucun mot de passe dans ce fichier : ils viennent du .env, par compose.yaml.
# Pas de « -u » : sans le bit exécutable, l'image lit ce script dans son propre shell, qui ne le supporterait pas.
set -eo pipefail

if [ "$DB_USER" = "$DB_MIGRATION_USER" ]; then
    echo "ERREUR : DB_USER et DB_MIGRATION_USER doivent être deux comptes différents (.env)." >&2
    exit 1
fi

# \getenv lit les valeurs dans l'environnement ; :"nom" et :'nom' les échappent (identifiant, texte).
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres <<-'EOSQL'
	\getenv db_name DB_NAME
	\getenv migration_user DB_MIGRATION_USER
	\getenv migration_password DB_MIGRATION_PASSWORD
	\getenv app_user DB_USER
	\getenv app_password DB_PASSWORD

	CREATE ROLE :"migration_user" LOGIN PASSWORD :'migration_password';
	CREATE ROLE :"app_user" LOGIN PASSWORD :'app_password';
	CREATE DATABASE :"db_name" OWNER :"migration_user";
	REVOKE ALL ON DATABASE :"db_name" FROM PUBLIC;
	GRANT CONNECT ON DATABASE :"db_name" TO :"app_user";

	-- Chez un hébergeur comme Azure, le schéma « public » appartient à ses administrateurs, pas au propriétaire de la
	-- base : sans cette ligne, Flyway ne pourrait pas y créer les tables.
	\connect :"db_name"
	ALTER SCHEMA public OWNER TO :"migration_user";
EOSQL
