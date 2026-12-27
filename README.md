# bsf-auth

[![CI](https://github.com/AsKing07/bsf-auth/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/AsKing07/bsf-auth/actions/workflows/ci.yml)

Service d'authentification partagé entre les trois produits du programme B-School Factory : Portail, Référentiel de compétences et Passeport Digital. Il porte les **comptes**, les **rôles** et l'émission des **jetons**.

> **État : connexion et comptes en base.** Les jetons ont la forme fixée par le [contrat publié](https://github.com/AsKing07/bsf-contracts/blob/main/auth/openapi.yaml) ([BSF-11](https://bschool.atlassian.net/browse/BSF-11)), et les comptes, mots de passe et autorisations vivent dans PostgreSQL ([BSF-53](https://bschool.atlassian.net/browse/BSF-53)). Il manque encore l'annuaire et l'administration des comptes : voir [« Ce que le service ne fait pas encore »](#ce-que-le-service-ne-fait-pas-encore).

## Ce que le service fournit

- Comptes et rôles communs aux trois produits.
- **Authentification unique (SSO)** : une seule page de connexion, hébergée ici, pour les trois produits. Un utilisateur déjà connecté sur l'un obtient son jeton sur les autres sans ressaisir son mot de passe.
- Cycle de vie des comptes par **lien à usage unique** envoyé par e-mail : création de compte par un administrateur, et mot de passe oublié. Aucun mot de passe ne circule.
- Désactivation des comptes, jamais de suppression (traçabilité des décisions passées).

## Architecture

`bsf-auth` est un **fournisseur OpenID Connect** bâti sur Spring Authorization Server. Il émet des **jetons JWT signés en RS256** et publie sa clé publique sur un endpoint JWKS, afin que les autres produits **valident les jetons sans nous appeler** — notre disponibilité n'est pas un point de panne pour le programme.

La **page de connexion vit dans ce dépôt** (décision **D-040**), aux couleurs du Portail, et sert les trois produits. Ni formulaire dans le Portail, ni page servie par le Portail : les deux variantes perdent le SSO ou dépendent de cookies tiers.

### Pour les squads Référentiel et Passeport — valider un jeton

| Élément | Valeur |
|---|---|
| Découverte OIDC | `/.well-known/openid-configuration` |
| Clé publique (JWKS) | **`/.well-known/jwks.json`** — et non le chemin `/oauth2/jwks` par défaut du framework |
| Algorithme | RS256 |
| Type de client | **public**, sans secret, **PKCE obligatoire** (une application web ne peut pas garder de secret) |

Quatre règles à connaître avant d'implémenter votre validation (décisions du 02/11/2026) :

1. **Ne vérifiez pas l'audience (`aud`)** (D-042). Acceptez tout jeton d'accès émis par `bsf-auth` dont la **signature** (JWKS), l'**émetteur** (`iss`) et l'**expiration** sont valides, puis décidez des droits à partir du claim `roles`. Un même jeton sert ainsi pour les trois produits : le Portail appelle votre API avec son propre jeton.
2. **Autorisez à partir du jeton d'accès** : il porte le claim `roles` (sans préfixe `ROLE_`). L'`id_token` porte aussi `roles` (D-043), mais seulement pour l'affichage côté front (montrer ou masquer un bouton).
3. **La seule façon de se connecter est le flux OIDC** (code d'autorisation + PKCE, redirection vers la page de `bsf-auth`). Il n'existe pas d'endpoint qui reçoive un mot de passe en JSON (D-044). L'autorisation doit être lancée par une **navigation** du navigateur, jamais par un appel AJAX.
4. **Le claim `sub` est l'UUID v4 de l'utilisateur**, jamais réaffecté : c'est la clé à stocker pour rattacher vos données à une personne. Les jetons portent aussi `email`.

Le **contrat OpenAPI** de ce service est publié dans [`bsf-contracts`](https://github.com/AsKing07/bsf-contracts/blob/main/auth/openapi.yaml), pas ici ([BSF-11](https://bschool.atlassian.net/browse/BSF-11)). C'est lui qui fait foi ; ce tableau n'en est qu'un résumé.

## Contenu du dépôt

| Dossier | Contenu |
|---|---|
| `backend/` | Service Spring Boot, aligné sur le contrat BSF-11 |
| `docs/` | Documentation technique, décisions d'architecture (ADR) |
| `compose.yaml`, `docker/` | Environnement local : PostgreSQL et collecteur de mails (BSF-52) |
| `.github/` | Modèle de pull request, et la CI (BSF-51) |

## Lancer le service

Prérequis : **JDK 25** (ADR-002) et **Docker** allumé. Si Maven répond `release version 25 not supported`, `JAVA_HOME` désigne un JDK plus ancien : `./mvnw -version` montre lequel. Maven n'a pas à être installé : le **Maven Wrapper** (`mvnw`, `mvnw.cmd`) télécharge Maven 3.9.11 au premier lancement.

1. Copier `.env.example` en `.env` **à la racine du dépôt**, et y renseigner :

| Variable | Valeur en local |
|---|---|
| `DB_PASSWORD`, `DB_MIGRATION_PASSWORD` | Deux mots de passe au choix, lettres et chiffres uniquement |
| `ADMIN_INITIAL_EMAIL` | Une adresse fictive, par exemple `admin@exemple.test` |
| `ADMIN_INITIAL_PASSWORD` | Au choix, 12 caractères au moins |
| `BSF_DEV_PASSWORD` | Au choix : le mot de passe commun des comptes fictifs ci-dessous |

2. Démarrer la base, puis le service :

```bash
docker compose up -d --wait
cd backend
./mvnw spring-boot:run                          # http://127.0.0.1:9000 (Windows : mvnw.cmd)
```

Au démarrage, le service applique les migrations, puis crée les comptes qui manquent. Il **refuse de démarrer** si la base ne répond pas, ou si elle n'a aucun administrateur actif et que ses deux variables sont vides (D-097) ; le message dit quoi corriger.

Les tests, eux, créent leurs propres bases et ne touchent jamais à celle du poste :

```bash
./mvnw clean test                               # 114 tests attendus, 0 échec
```

Le fichier `.env` n'est jamais versionné. Il est lu au démarrage s'il existe (format `NOM=valeur`, **sans guillemets ni `export`**) ; une vraie variable d'environnement passe avant lui, et `--bsf.env-file=...` désigne un autre fichier.

### Comptes créés au démarrage

- **Premier administrateur** (D-045) : seulement si la base n'en a aucun d'actif. Il devra changer son mot de passe à la première connexion ; c'est enregistré en base, l'écran arrive avec [BSF-72](https://bschool.atlassian.net/browse/BSF-72).
- **Comptes fictifs** : seulement si `BSF_DEV_PASSWORD` est rempli. **À laisser vide partout ailleurs que sur un poste de développement.** Vider la variable plus tard ne supprime pas ceux qui existent.

Un compte déjà en base n'est jamais modifié : changer une de ces variables ensuite n'a pas d'effet sur lui. Pour repartir de zéro : `docker compose down -v`, puis `docker compose up -d --wait`.

Les comptes fictifs se connectent avec leur **adresse e-mail** — mêmes UUID que les exemples du contrat :

| Adresse | Rôles | État |
|---|---|---|
| `alice.martin@exemple.test` | `ALTERNANT` (M2I) | actif |
| `hugo.nguyen@exemple.test` | `ALTERNANT` (M2I) | actif |
| `bruno.petit@exemple.test` | `ALTERNANT` (MAALSI) | **désactivé** : connexion refusée |
| `claire.durand@exemple.test` | `TUTEUR` | actif |
| `david.leroy@exemple.test` | `REFERENT_M2I` | actif |
| `fanny.moreau@exemple.test` | `RESPONSABLE_PEDAGOGIQUE`, `PORTEUR` | actif |

Clients déclarés (D-076) : `portail-dev` (retour `http://localhost:4200/callback`) et `passeport-dev` (retour `http://localhost:4201/callback`), portées `openid profile email`. Ces adresses se règlent dans le `.env` (voir [Applications autorisées](#applications-autorisées-adresses-de-retour-et-cors)). Après connexion directe, `/` répond 404 — normal, il n'y a pas de page d'accueil.

Les variables d'environnement visées par le service sont listées dans [`.env.example`](.env.example) ; copier ce fichier en `.env` en local, sans jamais le versionner.

### Applications autorisées (adresses de retour et CORS)

`bsf-auth` n'accepte une application que si **deux réglages** la connaissent, et ils doivent bouger ensemble :

| Variable (`.env` ou environnement) | Rôle | Par défaut |
|---|---|---|
| `BSF_PORTAIL_REDIRECT_URI` | Où `bsf-auth` renvoie l'utilisateur après connexion au Portail | `http://localhost:4200/callback` |
| `BSF_PASSEPORT_REDIRECT_URI` | Idem pour le Passeport | `http://localhost:4201/callback` |
| `BSF_PORTAIL_POST_LOGOUT_URI`, `BSF_PASSEPORT_POST_LOGOUT_URI` | Où ramener l'utilisateur après une déconnexion. Comparée au caractère près | `http://localhost:4200/`, `http://localhost:4201/` |
| `BSF_CORS_ALLOWED_ORIGINS` | Origines (`schéma://hôte:port`, séparées par des virgules) autorisées à appeler `/oauth2/token`, `/.well-known/*`, `/userinfo` et `/api/**` depuis le navigateur | `http://localhost:4200,http://localhost:4201` |

Sans ces lignes, ce sont les valeurs du développement local (D-076). Si une adresse de retour n'a pas son origine dans `BSF_CORS_ALLOWED_ORIGINS`, un avertissement s'affiche au démarrage : l'application serait redirigée vers la connexion mais ne pourrait pas échanger son code. Exemple, Portail lancé sur le port 4300 :

```properties
BSF_PORTAIL_REDIRECT_URI=http://localhost:4300/callback
BSF_CORS_ALLOWED_ORIGINS=http://localhost:4300,http://localhost:4201
```

Les adresses de production se déclareront de la même façon, une fois l'hébergement choisi (ADR-006). Aucun cookie n'est accepté en CORS. Les tests ignorent le `.env` du poste : ils valent pour la configuration par défaut.

Avec la portée `profile`, l'`id_token` porte aussi `given_name` et `family_name` (claims standard d'OpenID Connect), pour l'affichage ; jamais le jeton d'accès.

### Durée des connexions et déconnexion

Règles fixées par l'ADR-003, dans `bsf-portail/docs/adr/`.

| | Durée | À l'expiration |
|---|---|---|
| **Jeton d'accès** | 30 minutes | L'application renvoie l'utilisateur vers `/oauth2/authorize`, par une navigation : il revient avec un nouveau jeton, sans rien saisir |
| **Session commune** | 8 heures sans activité | Le mot de passe est redemandé |

Il n'y a pas de jeton de renouvellement : le framework n'en émet pas pour une application web sans secret.

**Se déconnecter** : envoyer l'utilisateur, par une navigation, sur `end_session_endpoint` (`/connect/logout`) avec deux paramètres, `id_token_hint` (son `id_token`) et `post_logout_redirect_uri` (l'adresse déclarée ci-dessus). La session commune se ferme : le Portail **et** le Passeport redemanderont le mot de passe. Un jeton déjà émis reste valable jusqu'à son expiration.

### Clé de signature

La clé privée signe les jetons ; les autres produits les vérifient avec la clé publique, publiée sur `/.well-known/jwks.json`.

| Situation | Que mettre dans `JWT_SIGNING_KEY_PATH` |
|---|---|
| **Poste de développement** (`BSF_DEV_PASSWORD` rempli) | Rien : une clé temporaire est créée à chaque démarrage. Après un redémarrage, il faut un nouveau jeton |
| **Partout ailleurs** | Le chemin **complet** du fichier de clé. Sans lui, le service refuse de démarrer |

Créer une clé, dans un dossier **hors de tout dépôt** :

```bash
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out bsf-auth-signing.pem
```

Sous Windows, `openssl` est fourni avec Git : lancer la commande dans **Git Bash**. Ce fichier est un secret : ni dans un dépôt, ni dans un message, ni dans un ticket.

**Si la clé fuit** : en créer une nouvelle, remplacer le fichier, redémarrer `bsf-auth`, puis prévenir le Passeport, qui doit oublier l'ancienne clé publique (redémarrer son API suffit). Chacun obtient alors un nouveau jeton ; aucune donnée n'est perdue. Hors fuite, la clé ne change pas.

### La page de connexion

Servie par `bsf-auth` sur `/login` (D-040), d'après la maquette **BSF-30** du fichier Figma « Portail B-School Factory — Maquettes » : variables du design system, logo exporté du composant `Logo / Symbole`, polices Barlow et Noto Sans **hébergées ici** (licence OFL, `static/fonts/`), aucun appel à un service tiers.

| État | Quand |
|---|---|
| Connexion | Par défaut ; un encadré indique le produit d'origine quand on arrive par le flux OIDC (« redirigé depuis le Passeport digital ») |
| Identifiants invalides | Adresse inconnue **ou** mot de passe faux : même message, l'adresse saisie reste affichée |
| Accès impossible | Compte désactivé, **seulement si le mot de passe est correct** : sans lui, rien ne révèle que le compte existe |

### Changer son mot de passe

`PUT /api/v1/me/password` avec le jeton d'accès, corps `{ "currentPassword", "newPassword" }` → **204**.
400 `MOT_DE_PASSE_INCORRECT` si l'ancien est faux ; 400 `MOT_DE_PASSE_NON_CONFORME` si le nouveau fait moins de 12 caractères (règle **provisoire**) ou égale l'ancien ; 401 sans jeton valide. Les jetons émis avant le changement sont refusés **par l'API de `bsf-auth`** ; les autres produits, qui vérifient hors ligne, les acceptent jusqu'à leur expiration (30 minutes au plus).

### Lire les entités

`GET /api/v1/entities` avec un jeton d'accès → toutes les entités, triées par libellé : code, libellé et `active`. Une entité inactive n'est plus à proposer dans un formulaire, mais reste dans la liste. Ouverte à tout utilisateur connecté ; 401 sans jeton valide.

## Ce que le service ne fait pas encore

Ne pas supposer ces points acquis :

| Limite | Conséquence |
|---|---|
| **Session de connexion en mémoire** | Après un redémarrage, l'utilisateur ressaisit son mot de passe. Son compte, lui, est en base |
| Un compte désactivé **n'obtient plus de jeton**, mais le dernier émis reste valable jusqu'à son expiration (**30 minutes**) | Les autres produits vérifient les jetons sans nous appeler (D-019). Compromis accepté par l'ADR-003, à revoir avant tout usage de données réelles |
| Pas d'**annuaire** ni d'**administration des comptes** | Seule la lecture des entités est en place ; les autres routes du contrat restent à coder ([BSF-70](https://bschool.atlassian.net/browse/BSF-70), [BSF-20](https://bschool.atlassian.net/browse/BSF-20), [BSF-22](https://bschool.atlassian.net/browse/BSF-22)) |
| « Mot de passe oublié ? » **affiché mais inactif** | Le parcours de réinitialisation arrivera d'un bloc, envoi d'e-mail compris ([BSF-21](https://bschool.atlassian.net/browse/BSF-21)) ; les liens du pied de page sont du texte tant que leurs pages n'existent pas |
| **HTTP**, pas HTTPS | Valable en local seulement. Hors local : ADR-006 |
| La déconnexion existe, mais **aucun bouton ne l'appelle encore** dans le Portail | Il arrive avec [BSF-84](https://bschool.atlassian.net/browse/BSF-84) |

## Sécurité

Ce dépôt est **public** (décision D-038 : la protection de la branche principale n'est pas disponible sur un dépôt privé de compte gratuit). En conséquence, sans exception :

- Aucune clé privée, aucun mot de passe, aucun jeton dans le dépôt — **y compris dans une migration de base**.
- Aucun secret dans les journaux d'intégration continue.
- Les données de développement, de test et de démonstration sont **fictives**. Aucun nom réel de personne, aucune donnée d'entreprise.
- `main` est protégée : pull request obligatoire, une approbation, aucune poussée directe (D-036).

## Environnement local

`compose.yaml` démarre PostgreSQL et un collecteur de mails, dans les versions du projet. Seul prérequis : **Docker**.

1. Copier `.env.example` en `.env` à la racine du dépôt (`cp .env.example .env`, ou `Copy-Item .env.example .env` sous PowerShell).
2. Y renseigner `DB_PASSWORD` et `DB_MIGRATION_PASSWORD` : deux mots de passe au choix, **lettres et chiffres uniquement**.
3. Démarrer :

```bash
docker compose up -d --wait     # rend la main quand la base est vraiment prête
```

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

Vérifier le collecteur : envoyer un mail fictif, puis le lire sur <http://localhost:8025>.

```powershell
# PowerShell
$mail = '{"From":{"Email":"bsf@exemple.test"},"To":[{"Email":"alice.martin@exemple.test"}],"Subject":"Essai","Text":"Bonjour"}'
Invoke-RestMethod -Method Post -Uri http://localhost:8025/api/v1/send -ContentType application/json -Body $mail
```

```bash
# bash
curl -H 'Content-Type: application/json' http://localhost:8025/api/v1/send -d '{"From":{"Email":"bsf@exemple.test"},"To":[{"Email":"alice.martin@exemple.test"}],"Subject":"Essai","Text":"Bonjour"}'
```

> `bsf-auth` n'envoie pas encore de mail : le collecteur prépare l'invitation et la réinitialisation (BSF-20, BSF-21).

## Base de données

Le schéma de `bsf-auth` est écrit en **migrations Flyway** (outil retenu pour les deux dépôts : justification dans le README de `bsf-portail`), dans [`backend/src/main/resources/db/migration`](backend/src/main/resources/db/migration) :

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

Comme pour le Portail : une migration fusionnée ne se modifie jamais, et aucun compte ni aucune donnée réelle n'entre dans une migration. Les tests demandent Docker (Testcontainers), ou un serveur PostgreSQL 18 désigné par `BSF_TEST_POSTGRES_URL` (voir le README de `bsf-portail`).

## Contribuer

Voir [CONTRIBUTING.md](CONTRIBUTING.md).

### Avant d'ouvrir une pull request

La [CI](.github/workflows/ci.yml) vérifie chaque pull request vers `main` : dépendances, format et lint, build, tests. Pour éviter un aller-retour, depuis `backend/` :

```bash
./mvnw spotless:apply                           # met le code en forme
./mvnw clean test                               # compile (tout avertissement est une erreur) et lance les tests
```

- **Format** : [palantir-java-format](https://github.com/palantir/palantir-java-format), appliqué par Spotless. Personne ne règle l'indentation à la main, et une relecture ne porte que sur le fond.
- **Lint** : le compilateur Java, avec `-Xlint` et `-Werror`. Un avertissement se corrige ; à défaut, il s'écarte à l'endroit précis par `@SuppressWarnings`, avec la raison en commentaire.

## Maintenance

Squad Portail. Le suivi du travail se fait dans le projet Jira `BSF`.
