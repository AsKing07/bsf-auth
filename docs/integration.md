# Utiliser `bsf-auth` depuis un autre produit

Pour les équipes du Portail, du Référentiel et du Passeport. Une seule page de connexion sert les trois produits : un utilisateur déjà connecté sur l'un entre dans les autres sans ressaisir son mot de passe.

## Valider un jeton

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

## Durée des connexions et déconnexion

Règles fixées par l'ADR-003, dans `bsf-portail/docs/adr/`.

| | Durée | À l'expiration |
|---|---|---|
| **Jeton d'accès** | 30 minutes | L'application renvoie l'utilisateur vers `/oauth2/authorize`, par une navigation : il revient avec un nouveau jeton, sans rien saisir |
| **Session commune** | 8 heures sans activité | Le mot de passe est redemandé |

Il n'y a pas de jeton de renouvellement : le framework n'en émet pas pour une application web sans secret.

**Se déconnecter** : envoyer l'utilisateur, par une navigation, sur `end_session_endpoint` (`/connect/logout`) avec deux paramètres, `id_token_hint` (son `id_token`) et `post_logout_redirect_uri` (l'adresse déclarée dans la [configuration](configuration.md#applications-autorisées)). La session commune se ferme : le Portail **et** le Passeport redemanderont le mot de passe. Un jeton déjà émis reste valable jusqu'à son expiration.

## Changer son mot de passe

`PUT /api/v1/me/password` avec le jeton d'accès, corps `{ "currentPassword", "newPassword" }` → **204**.
400 `MOT_DE_PASSE_INCORRECT` si l'ancien est faux ; 400 `MOT_DE_PASSE_NON_CONFORME` si le nouveau fait moins de 12 caractères (règle **provisoire**) ou égale l'ancien ; 401 sans jeton valide. Les jetons émis avant le changement sont refusés **par l'API de `bsf-auth`** ; les autres produits, qui vérifient hors ligne, les acceptent jusqu'à leur expiration (30 minutes au plus).

## Lire les entités

`GET /api/v1/entities` avec un jeton d'accès → toutes les entités, triées par libellé : code, libellé et `active`. Une entité inactive n'est plus à proposer dans un formulaire, mais reste dans la liste. Ouverte à tout utilisateur connecté ; 401 sans jeton valide.

## Essayer une route avec Swagger

La page s'ouvre au démarrage si `BSF_SWAGGER=true` dans `.env`. Sinon : `http://localhost:9000`.

1. Se connecter au Portail, `http://localhost:4200`.
2. Appuyer sur F12, onglet « Console », et taper `copy(sessionStorage.getItem('access_token'))` : le jeton est copié.
3. Dans Swagger, cliquer sur « Authorize », coller le jeton, valider.

Le jeton dure 30 minutes. Il vaut un mot de passe : ne pas le partager.
