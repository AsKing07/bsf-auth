# bsf-auth

Service d'authentification partagé entre les trois produits du programme B-School Factory : Portail, Référentiel de compétences et Passeport Digital. Il porte les **comptes**, les **rôles** et l'émission des **jetons**.

> **État : prototype aligné sur le contrat.** Le spike [BSF-9](https://bschool.atlassian.net/browse/BSF-9) a démontré le flux OpenID Connect le 02/11/2026 (D-019 validée). Depuis le 15/12 ([BSF-10](https://bschool.atlassian.net/browse/BSF-10)), les jetons ont la forme fixée par le contrat de [BSF-11](https://bschool.atlassian.net/browse/BSF-11) (40 tests automatisés). Ce n'est **pas encore le service** : voir [« Ce que le prototype ne fait pas »](#ce-que-le-prototype-ne-fait-pas) avant de construire dessus.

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

Le **contrat OpenAPI** de ce service sera publié dans [`bsf-contracts`](https://github.com/AsKing07/bsf-contracts), pas ici ([BSF-11](https://bschool.atlassian.net/browse/BSF-11)). Une fois publié, c'est lui qui fera foi ; ce tableau n'en est qu'un résumé.

## Contenu du dépôt

| Dossier | Contenu |
|---|---|
| `backend/` | Service Spring Boot. Prototype issu du spike BSF-9, aligné sur le contrat BSF-11 |
| `docs/` | Documentation technique, décisions d'architecture (ADR) |
| `compose.yaml`, `docker/` | Environnement local : PostgreSQL et collecteur de mails (BSF-52) |
| `.github/` | Modèle de pull request |

## Lancer le prototype

Prérequis : **JDK 25** (ADR-002), et Docker allumé pour les tests des migrations (voir [Base de données](#base-de-données)). Si Maven répond `release version 25 not supported`, `JAVA_HOME` désigne un JDK plus ancien : `./mvnw -version` montre lequel. Maven n'a pas à être installé : le **Maven Wrapper** (`mvnw`, `mvnw.cmd`) télécharge Maven 3.9.11 au premier lancement.

```bash
cd backend
./mvnw clean test                               # 73 tests attendus, 0 échec (Windows : mvnw.cmd)
```

Pour le démarrer et voir la page de connexion dans un navigateur, le plus simple : copier `.env.example` en `.env` **à la racine du dépôt**, y renseigner `BSF_DEV_PASSWORD`, puis :

```bash
cd backend
./mvnw spring-boot:run                          # http://127.0.0.1:9000 (Windows : mvnw.cmd)
```

Le fichier `.env` n'est jamais versionné. Il est lu au démarrage s'il existe (format `NOM=valeur`, **sans guillemets ni `export`**) ; une vraie variable d'environnement passe avant lui, et `--bsf.env-file=...` désigne un autre fichier. Sans `.env`, la variable suffit :

```powershell
$env:BSF_DEV_PASSWORD="<au choix>"              # PowerShell ; bash : export BSF_DEV_PASSWORD=...
mvnw.cmd spring-boot:run
```

L'application **refuse de démarrer sans ce mot de passe** : il n'y en a aucun dans le dépôt. Il est commun à tous les comptes fictifs, qui se connectent avec leur **adresse e-mail** — mêmes UUID que les exemples du contrat :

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
| `BSF_CORS_ALLOWED_ORIGINS` | Origines (`schéma://hôte:port`, séparées par des virgules) autorisées à appeler `/oauth2/token`, `/.well-known/*`, `/userinfo` et `/api/**` depuis le navigateur | `http://localhost:4200,http://localhost:4201` |

Sans ces lignes, ce sont les valeurs du développement local (D-076). Si une adresse de retour n'a pas son origine dans `BSF_CORS_ALLOWED_ORIGINS`, un avertissement s'affiche au démarrage : l'application serait redirigée vers la connexion mais ne pourrait pas échanger son code. Exemple, Portail lancé sur le port 4300 :

```properties
BSF_PORTAIL_REDIRECT_URI=http://localhost:4300/callback
BSF_CORS_ALLOWED_ORIGINS=http://localhost:4300,http://localhost:4201
```

Les adresses de production se déclareront de la même façon, une fois l'hébergement choisi (ADR-006). Aucun cookie n'est accepté en CORS. Les tests ignorent le `.env` du poste : ils valent pour la configuration par défaut.

Avec la portée `profile`, l'`id_token` porte aussi `given_name` et `family_name` (claims standard d'OpenID Connect), pour l'affichage ; jamais le jeton d'accès.

### La page de connexion

Servie par `bsf-auth` sur `/login` (D-040), d'après la maquette **BSF-30** du fichier Figma « Portail B-School Factory — Maquettes » : variables du design system, logo exporté du composant `Logo / Symbole`, polices Barlow et Noto Sans **hébergées ici** (licence OFL, `static/fonts/`), aucun appel à un service tiers.

| État | Quand |
|---|---|
| Connexion | Par défaut ; un encadré indique le produit d'origine quand on arrive par le flux OIDC (« redirigé depuis le Passeport digital ») |
| Identifiants invalides | Adresse inconnue **ou** mot de passe faux : même message, l'adresse saisie reste affichée |
| Accès impossible | Compte désactivé, **seulement si le mot de passe est correct** : sans lui, rien ne révèle que le compte existe |

### Changer son mot de passe

`PUT /api/v1/me/password` avec le jeton d'accès, corps `{ "currentPassword", "newPassword" }` → **204**.
400 `MOT_DE_PASSE_INCORRECT` si l'ancien est faux ; 400 `MOT_DE_PASSE_NON_CONFORME` si le nouveau fait moins de 12 caractères (règle **provisoire**) ou égale l'ancien ; 401 sans jeton valide. Les jetons émis avant le changement sont refusés **par l'API de `bsf-auth`** ; les autres produits, qui vérifient hors ligne, les acceptent jusqu'à leur expiration (durée de vie : ADR-003). En mémoire : un redémarrage rétablit le mot de passe de développement.

## Ce que le prototype ne fait pas

À traiter avant d'en faire un service — ne pas supposer ces points acquis :

| Limite | Conséquence |
|---|---|
| Clé de signature **régénérée à chaque démarrage** | Tout redémarrage invalide les jetons émis. Il faut une clé persistante hors dépôt, avec rotation par `kid` |
| Comptes (fictifs), mots de passe, clients et autorisations **en mémoire** | Rien n'est persisté. Les **migrations de la base sont écrites et testées** ([BSF-53](https://bschool.atlassian.net/browse/BSF-53), voir [Base de données](#base-de-données)) ; le service n'y est **pas encore branché**, c'est la suite de BSF-53, maintenant que l'[environnement local](#environnement-local) existe |
| « Mot de passe oublié ? » **affiché mais inactif** | Le parcours de réinitialisation arrivera d'un bloc, envoi d'e-mail compris ([BSF-21](https://bschool.atlassian.net/browse/BSF-21)) ; les liens du pied de page sont du texte tant que leurs pages n'existent pas |
| **HTTP**, pas HTTPS | Valable en local seulement. Hors local : ADR-006 |
| Pas de **jetons de rafraîchissement**, pas de **déconnexion** | À décider dans ADR-003 ([BSF-54](https://bschool.atlassian.net/browse/BSF-54)) |

Les versions retenues par le prototype — Spring Boot 4.1.2, Spring Authorization Server via Spring Security 7 — **ne préjugent pas d'ADR-002** ([BSF-44](https://bschool.atlassian.net/browse/BSF-44)). Elles en sont une donnée d'entrée : le prototype montre que cette combinaison répond à notre besoin.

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
| PostgreSQL 18.6 | `localhost:5433` | Base `bsf_auth`, avec ses deux comptes, sans aucune table : c'est Flyway qui les crée |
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

> `bsf-auth` n'utilise encore **ni cette base, ni ce collecteur** : il garde ses comptes en mémoire et n'envoie pas de mail. Cet environnement prépare son branchement (BSF-53, puis BSF-20 et BSF-21). Pour essayer la page de connexion aujourd'hui, Docker n'est pas nécessaire.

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

**Où en est le service** : il ne lit pas encore cette base. Les migrations sont vérifiées par les tests (`AuthMigrationsTest`, sur un vrai PostgreSQL 18), mais Flyway et PostgreSQL ne sont déclarés qu'en portée `test` dans le `pom.xml`. Brancher le service sur la base (annuaire, mots de passe, premier administrateur créé au démarrage, autorisations OAuth2) le rendra dépendant d'un PostgreSQL pour démarrer : c'est pourquoi l'[environnement local](#environnement-local) (BSF-52) est venu d'abord, pour que personne, ni dans l'équipe ni au Passeport, ne se retrouve sans service.

Comme pour le Portail : une migration fusionnée ne se modifie jamais, et aucun compte ni aucune donnée réelle n'entre dans une migration. Les tests demandent Docker (Testcontainers), ou un serveur PostgreSQL 18 désigné par `BSF_TEST_POSTGRES_URL` (voir le README de `bsf-portail`).

## Contribuer

Voir [CONTRIBUTING.md](CONTRIBUTING.md).

## Maintenance

Squad Portail. Le suivi du travail se fait dans le projet Jira `BSF`.
