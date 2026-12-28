# Configurer `bsf-auth`

Toutes les variables sont dans [`.env.example`](../.env.example), avec une explication. Le fichier `.env` est lu au démarrage (format `NOM=valeur`, **sans guillemets ni `export`**). Une vraie variable d'environnement passe avant lui.

## Comptes créés au démarrage

- **Premier administrateur** (D-045) : seulement si la base n'en a aucun d'actif. Sans ses deux variables, le service refuse alors de démarrer (D-097).
- **Comptes fictifs** : seulement si `BSF_DEV_PASSWORD` est rempli. **À laisser vide partout ailleurs que sur son poste.** Vider la variable plus tard ne supprime pas ceux qui existent.

Un compte déjà en base n'est jamais modifié.

## Adresse publique

Une fois hébergé, `bsf-auth` doit connaître son adresse : `BSF_PUBLIC_URL`, en `https`, **sans barre finale**. Elle est écrite dans chaque jeton, et les autres produits la comparent au caractère près. Mal écrite, elle empêche le démarrage. Sur son poste, la laisser vide.

L'hébergeur reçoit les visites en HTTPS et les transmet en HTTP. `bsf-auth` lit les en-têtes `X-Forwarded-*` pour garder des adresses en `https`, seulement s'ils viennent d'un réseau privé.

## Applications autorisées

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

Les adresses de production se déclareront de la même façon, au premier déploiement (BSF-105). Aucun cookie n'est accepté en CORS. Les tests ignorent le `.env` du poste : ils valent pour la configuration par défaut.

Avec la portée `profile`, l'`id_token` porte aussi `given_name` et `family_name` (claims standard d'OpenID Connect), pour l'affichage ; jamais le jeton d'accès.

## Clé de signature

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

## La page de connexion

Servie par `bsf-auth` sur `/login` (D-040), d'après la maquette **BSF-30** du fichier Figma « Portail B-School Factory — Maquettes » : variables du design system, logo exporté du composant `Logo / Symbole`, polices Barlow et Noto Sans **hébergées ici** (licence OFL, `static/fonts/`), aucun appel à un service tiers.

| État | Quand |
|---|---|
| Connexion | Par défaut ; un encadré indique le produit d'origine quand on arrive par le flux OIDC (« redirigé depuis le Passeport digital ») |
| Identifiants invalides | Adresse inconnue **ou** mot de passe faux : même message, l'adresse saisie reste affichée |
| Accès impossible | Compte désactivé, **seulement si le mot de passe est correct** : sans lui, rien ne révèle que le compte existe |
