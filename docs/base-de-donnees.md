# Base de données et mails en local

## Environnement Docker

| Service | Adresse sur le poste | Contenu |
|---|---|---|
| PostgreSQL 18.6 | `localhost:5433` | Base `bsf_auth`, avec ses deux comptes. Les tables sont créées par Flyway, au premier démarrage du service |
| Mailpit | <http://localhost:8025> | Tous les mails de développement. Il les garde et **n'envoie rien** : aucun ne peut atteindre une vraie boîte |

Rien n'est joignable depuis le réseau : les ports sont publiés sur `127.0.0.1` seulement. Chaque dépôt a son propre environnement et son port (`bsf-auth` : 5433, `bsf-portail` : 5434), différents du 5432 habituel : ils tournent côte à côte, même avec un PostgreSQL déjà installé sur le poste.

| Besoin | Commande |
|---|---|
| Voir l'état | `docker compose ps` |
| Lire les journaux de la base | `docker compose logs db` |
| Ouvrir une console SQL | `docker compose exec db psql -U postgres bsf_auth` |
| Arrêter, **en gardant les données** | `docker compose down` |
| ⚠️ Tout remettre à zéro, **données effacées** | `docker compose down -v`, puis `docker compose up -d --wait` |

**À savoir** : la base et ses comptes ne sont créés qu'au **tout premier** démarrage. Changer ensuite un nom ou un mot de passe dans `.env` n'a aucun effet sur une base existante : il faut une remise à zéro. Même chose si ce premier démarrage a échoué.


## Essayer le collecteur de mails

Envoyer un mail fictif, puis le lire sur <http://localhost:8025>.

```powershell
# PowerShell
$mail = '{"From":{"Email":"bsf@exemple.test"},"To":[{"Email":"alice.martin@exemple.test"}],"Subject":"Essai","Text":"Bonjour"}'
Invoke-RestMethod -Method Post -Uri http://localhost:8025/api/v1/send -ContentType application/json -Body $mail
```

```bash
# bash
curl -H 'Content-Type: application/json' http://localhost:8025/api/v1/send -d '{"From":{"Email":"bsf@exemple.test"},"To":[{"Email":"alice.martin@exemple.test"}],"Subject":"Essai","Text":"Bonjour"}'
```

`bsf-auth` n'envoie pas encore de mail : cela arrive avec BSF-20 et BSF-21.

## Schéma et migrations

Le schéma de `bsf-auth` est écrit en **migrations Flyway** (choix expliqué dans `bsf-portail/docs/base-de-donnees.md`), dans [`backend/src/main/resources/db/migration`](../backend/src/main/resources/db/migration) :

| Migration | Contenu |
|---|---|
| `V1__create_auth_schema.sql` | `app_user`, `user_role`, `one_time_token`, `tutorship` : états du compte, adresse unique sans tenir compte de la casse, un rôle en vigueur une fois, un jeton valable par parcours, **un seul tuteur actif par alternant** (D-071) |
| `V2__load_roles.sql` | Le catalogue des 8 rôles du contrat publié (`RoleCode`). **Aucun compte** (D-045, RG-22) |
| `V3__create_authorization_server_tables.sql` | Les tables de Spring Authorization Server 7.1.2, **telles que livrées par le framework**, adaptées à PostgreSQL (`blob` → `text`, `timestamp` → `timestamptz`) |
| `V4__grant_application_role.sql` | Droits du compte applicatif : **aucune suppression de compte, de rôle ou de tutorat** (RG-19) ; seules les purges de jetons et d'autorisations OAuth2 sont permises |
| `V5__add_entities.sql` | Entités de l'entreprise, et entité **facultative** d'un compte (BSF-97) |
| `V6__load_entities.sql` | Les cinq entités, **fictives** : le dépôt est public |

**Comment le service s'en sert** :

- **SQL direct**, avec `JdbcClient`, sans JPA : peu de tables, et Spring Authorization Server fournit déjà ses propres classes JDBC. Ce choix ne vaut que pour `bsf-auth`.
- **Deux comptes PostgreSQL** : Flyway applique les migrations au démarrage avec le compte propriétaire ; le service travaille avec le compte restreint, qui ne peut supprimer aucun compte utilisateur (RG-19).
- **Les codes et jetons émis** sont dans `oauth2_authorization`, rattachés à l'UUID du compte. Une purge horaire supprime ceux qui ont expiré depuis plus d'un jour.
- **Les applications autorisées** (Portail, Passeport) restent dans le code et le `.env`, pas en base (D-076).

Comme pour le Portail : une migration fusionnée ne se modifie jamais, et aucun compte ni aucune donnée réelle n'entre dans une migration. Les tests demandent Docker (Testcontainers), ou un serveur PostgreSQL 18 désigné par `BSF_TEST_POSTGRES_URL` (voir `bsf-portail/backend/README.md`).
