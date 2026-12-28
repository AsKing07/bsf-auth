# `bsf-auth` en ligne

Adresse : **<https://bsf-auth.greensand-95c08554.belgiumcentral.azurecontainerapps.io>**

Données fictives seulement. Choix de l'hébergement : ADR-006, dans `bsf-portail/docs/adr/`.

| Élément | Valeur |
|---|---|
| Groupe de ressources | `rg-bsf-factory` |
| Application | `bsf-auth`, en Belgique : une seule instance, toujours allumée, 0,25 processeur et 0,5 Go |
| Base | `bsf-factory-db-dk`, PostgreSQL 18 `B1ms`, 32 Go. Au Danemark : plus de place en Belgique à la création |
| Image | `ghcr.io/asking07/bsf-auth`, publiée par la CI après chaque fusion dans `main` |

Le titulaire de l'abonnement lance ces commandes dans le Cloud Shell d'Azure. Les mots de passe et la clé de signature sont des secrets de l'application : **jamais dans un dépôt, un ticket ou un message public**.

## Mettre une nouvelle version en ligne

L'étiquette de l'image est le numéro complet du commit sur `main`. Attendre que « Publier l'image » soit au vert.

```bash
az containerapp update --name bsf-auth --resource-group rg-bsf-factory --image ghcr.io/asking07/bsf-auth:<commit>
```

L'ancienne version répond jusqu'à ce que la nouvelle soit prête. Ensuite, chacun doit se reconnecter.

**Vérifier** : la page `/login` s'affiche, et une connexion depuis le Portail aboutit.

## Revenir en arrière

La même commande, avec le commit précédent. Les versions déjà mises en ligne :

```bash
az containerapp revision list --name bsf-auth --resource-group rg-bsf-factory --all --query "[].{version:name, image:properties.template.containers[0].image, active:properties.active, creee:properties.createdTime}" -o table
```

⚠️ Une migration de la base ne se défait pas : l'ancienne version doit savoir lire la nouvelle base.

## Diagnostiquer

```bash
az containerapp logs show --name bsf-auth --resource-group rg-bsf-factory --tail 100 --format text
```

| Ce que l'on voit | Cause probable |
|---|---|
| 504 pendant plusieurs minutes | Le service ne démarre pas : lire les journaux |
| « permission denied for schema public » | La base n'a pas été créée avec `docker/db/init/01-create-accounts.sh` |
| Jetons refusés par un autre produit | `BSF_PUBLIC_URL` diffère de l'adresse que ce produit attend |

## Arrêter et rallumer

```bash
az containerapp revision deactivate --name bsf-auth --resource-group rg-bsf-factory --revision <version>
az containerapp revision activate --name bsf-auth --resource-group rg-bsf-factory --revision <version>
```

Rallumer **la veille** d'une démonstration, puis essayer une connexion.

## Surveiller le coût

Chaque semaine : portail Azure, **Abonnements** → **Analyse des coûts**. Un budget prévient par e-mail à 25, 50 et 75 % des 100 USD de crédit, mais ne coupe rien. Au-delà de 25 USD en un mois, arrêter l'application la nuit et le week-end (ADR-006).

## Créer une base chez un hébergeur

Le script de l'environnement Docker sert aussi en ligne. L'administrateur d'un hébergeur n'a pas tous les droits, d'où la variable `PGOPTIONS`. Remplir `PGHOST`, `PGPASSWORD`, `POSTGRES_USER` (l'administrateur), `DB_NAME`, `DB_USER`, `DB_PASSWORD`, `DB_MIGRATION_USER` et `DB_MIGRATION_PASSWORD`, puis :

```bash
PGSSLMODE=require PGOPTIONS="-c createrole_self_grant=set,inherit" bash docker/db/init/01-create-accounts.sh
```

## Pas encore fait

- Essai de restauration d'une sauvegarde.
- Limite du nombre d'essais de connexion : le mot de passe commun des comptes fictifs doit rester long.
- Mise en ligne automatique (BSF-106).
