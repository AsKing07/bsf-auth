# bsf-auth

[![CI](https://github.com/AsKing07/bsf-auth/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/AsKing07/bsf-auth/actions/workflows/ci.yml)

Le service de connexion commun aux trois produits de B-School Factory : Portail, Référentiel et Passeport. Il gère les **comptes**, les **rôles** et les **jetons**.

## Démarrer

Il faut **Docker** allumé, et **JDK 25** pour modifier le code. Seulement l'utiliser ? Voir [Sans installer Java](#sans-installer-java).

1. Copier `.env.example` en `.env`, à la racine du dépôt.
2. Y remplir ces cinq lignes :

| Variable | Valeur |
|---|---|
| `DB_PASSWORD`, `DB_MIGRATION_PASSWORD` | Au choix, lettres et chiffres seulement |
| `ADMIN_INITIAL_EMAIL` | `admin@exemple.test` |
| `ADMIN_INITIAL_PASSWORD` | Au choix, 12 caractères au moins |
| `BSF_DEV_PASSWORD` | Au choix : le mot de passe commun des comptes ci-dessous |

3. Lancer la base, puis le service :

```bash
docker compose up -d --wait
cd backend
./mvnw spring-boot:run        # Windows : mvnw.cmd spring-boot:run
```

Le service écoute sur `http://localhost:9000`. Une page Swagger s'ouvre, avec ses routes. Pour les essayer : [docs/integration.md](docs/integration.md#essayer-une-route-avec-swagger).

### Sans installer Java

Pour brancher un autre produit sur `bsf-auth`, Docker suffit. Remplir `.env` comme ci-dessus (étapes 1 et 2), puis lancer à la racine du dépôt :

```bash
docker compose --profile service up -d --build --wait
```

La base, les mails et le service démarrent ensemble. La première fois prend quelques minutes. Tester : `http://localhost:9000/login` affiche la page de connexion.

| Besoin | Commande |
|---|---|
| Mettre à jour | `git pull`, puis la même commande |
| Lire les journaux | `docker compose logs auth` |
| Arrêter, en gardant les données | `docker compose --profile service down` |

Après un redémarrage, se reconnecter : la clé qui signe les jetons est nouvelle.

## Comptes pour essayer

Tous fictifs, avec le mot de passe de `BSF_DEV_PASSWORD`.

| Adresse | Rôle | Pour essayer |
|---|---|---|
| `emilie.robert@exemple.test` | Porteuse | Déposer et suivre des sujets |
| `fanny.moreau@exemple.test` | Responsable pédagogique et porteuse | Qualifier, orienter. Pas sur ses propres sujets |
| `david.leroy@exemple.test` | Référent M2I | Cadrer, composer une équipe M2I |
| `gabriel.simon@exemple.test` | Référent MAALSI | La même chose en MAALSI |
| `leo.garnier@exemple.test` | Expert | Voir les sujets qu'il soutient |
| `claire.durand@exemple.test` | Tutrice | |
| `alice.martin@`, `hugo.nguyen@`, `jules.michel@exemple.test` | Alternants M2I | |
| `ines.laurent@`, `karim.lefebvre@exemple.test` | Alternants MAALSI | |
| `bruno.petit@exemple.test` | Alternant MAALSI, **désactivé** | La connexion refusée |

L'administrateur est le compte de `ADMIN_INITIAL_EMAIL`.

## Problèmes fréquents

| Message | Solution |
|---|---|
| `release version 25 not supported` | `JAVA_HOME` désigne un ancien JDK. `./mvnw -version` montre lequel |
| `COMPILATION ERROR` juste après un `git pull` | L'éditeur a laissé des fichiers incomplets. Relancer avec `./mvnw clean spring-boot:run` |
| `port is already allocated` sur 9000 | `bsf-auth` tourne déjà, dans l'éditeur ou dans Docker. Arrêter l'un des deux |
| PostgreSQL ne répond pas | Allumer Docker, puis `docker compose up -d --wait` |
| PostgreSQL refuse un compte | Un mot de passe a changé dans `.env` après la création de la base. Tout remettre à zéro, **données effacées** : `docker compose down -v`, puis `docker compose up -d --wait` |

## Avant d'ouvrir une pull request

Depuis `backend/`, avec Docker allumé :

```bash
./mvnw spotless:apply         # met le code en forme
./mvnw clean test             # compile et lance les tests
```

La CI refait ces contrôles. Un avertissement du compilateur est une erreur. Règles de branches et de commits : [CONTRIBUTING.md](CONTRIBUTING.md).

## Aller plus loin

| Je cherche | Où |
|---|---|
| Vérifier un jeton, se déconnecter, appeler les routes | [docs/integration.md](docs/integration.md) |
| Adresses autorisées, clé de signature, page de connexion | [docs/configuration.md](docs/configuration.md) |
| Tables, migrations, commandes Docker, mails | [docs/base-de-donnees.md](docs/base-de-donnees.md) |
| La version en ligne : adresse, mise à jour, retour en arrière | [docs/deploiement.md](docs/deploiement.md) |
| Le contrat d'API, qui fait foi | [bsf-contracts](https://github.com/AsKing07/bsf-contracts/blob/main/auth/openapi.yaml) |

## Pas encore fait

| Manque | Ticket |
|---|---|
| Annuaire | BSF-70 |
| Créer et gérer les comptes | BSF-20, BSF-22 |
| Mot de passe oublié | BSF-21 |
| Bouton « Se déconnecter » dans le Portail | BSF-84 |

Un compte désactivé garde l'accès jusqu'à la fin de son jeton, 30 minutes au plus (ADR-003). Après un redémarrage du service, il faut se reconnecter.

Ce dépôt est **public** : aucun secret, aucune donnée réelle.
