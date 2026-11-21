# Audit VOLTA — version 1.0.10-audit

Audit réalisé le 21/11/2026 sur le VPS de production (www.voltaci.com), en
lecture seule. **Rien n'a été déployé** : la production tourne toujours sur
`1.0.9-pieces`. Toutes les corrections sont sur la branche `audit-1.0.10`, et
les images `1.0.10-audit` sont construites et sauvegardées sur le VPS.

---

## 1. État initial

| Élément | Constat |
|---|---|
| Code en production | `origin/main` 96be72d + 5 commits locaux (cbc35a9), images locales `ghcr.io/goat-worlds/volta-{backend,frontend}:1.0.9-pieces`. `origin/main` n'a pas avancé (vérifié par `git fetch`). |
| `/opt/volta/.env` | `VOLTA_VERSION=1.0.7`, `VOLTA_WEB_VERSION=1.0.9-pieces`, `VOLTA_BACKEND_VERSION=1.0.9-pieces` (non modifié). |
| Images de retour arrière | Les images `1.0.8-travaux` citées comme retour arrière **n'existent plus** (purgées par la tâche cron de 04:22). Seules les images 1.0.9-pieces en cours d'usage subsistent. Elles sont désormais aussi sauvegardées en `.tar.gz` (voir §9). |

## 2. Conteneurs, ressources, journaux

| Conteneur | Image | État | Redémarrage | Healthcheck | Mémoire |
|---|---|---|---|---|---|
| volta-web | frontend:1.0.9-pieces | Up 5 jours, healthy | unless-stopped | wget 127.0.0.1/index.html | ~4 Mo |
| volta-backend | backend:1.0.9-pieces | Up 5 jours, healthy, 0 redémarrage | unless-stopped | /actuator/health | ~377 Mo |
| volta-db | postgres:16-alpine | Up 5 semaines, healthy | unless-stopped | pg_isready | ~37 Mo |

* Aucune limite mémoire/CPU sur les conteneurs (hôte : 7,8 Go, 3,9 Go disponibles ; disque 24 % utilisé). Acceptable aujourd'hui.
* Journaux en `json-file`, 3 × 10 Mo : bornés.
* Backend : aucune erreur depuis le démarrage du 16/11. Deux avertissements cosmétiques au démarrage (dialecte Hibernate explicite ; « Using generated security password » de Spring, sans effet car l'authentification passe par le filtre de session).
* nginx : 19 222 réponses 200, 85 × 404 (sondes de robots `/assets/bypass.php`, `/assets/jquery-ui/…`, et un ancien `index-DH3_Yo6N.js` demandé par des navigateurs restés sur la version précédente). Aucune 5xx.
* PostgreSQL : aucune erreur dans les journaux.
* Traefik : une seule erreur ACME (`missing token`, 18/11) = requête de robot sur `/.well-known/acme-challenge/` ; aucun 522 ni erreur de connexion vers volta-web. Certificat Let's Encrypt `voltaci.com` + `www` valide jusqu'au **12/01/2027** (renouvellement automatique par Traefik).

### Ports publiés sur l'hôte

| Port | Propriétaire | Remarque |
|---|---|---|
| 80 / 443 | dokploy-traefik | Normal (Cloudflare → Traefik → volta-web via `dokploy-network`). |
| **8080** | **volta-web** (`WEB_PORT=8080`) | Ouvert dans ufw : le site est joignable en **HTTP clair** sur `http://45.9.190.98:8080`, en contournant Cloudflare et HTTPS (jetons de session en clair si quelqu'un l'utilise). Traefik n'en a pas besoin. |
| **3000** | **Dokploy** (panneau d'administration) | Ouvert à tout Internet dans ufw. |

Recommandation (non appliquée, interdite dans le périmètre) : publier volta-web sur `127.0.0.1:8080` ou supprimer `ports:` (Traefik passe par le réseau Docker), et restreindre 3000 à une IP d'administration ou à un tunnel SSH. Rappel : les ports publiés par Docker contournent ufw.

### Sauvegardes

`/opt/volta/backups/` ne contient que des **dumps manuels**, faits avant chaque déploiement (dernier : `volta-avant-1.0.9-pieces-20261116-0004.sql`). **Aucune sauvegarde automatique** (pas de cron), aucune copie hors du VPS, et le volume `volta-uploads` (photos, pièces) n'est jamais sauvegardé. Voir §10.

## 3. PostgreSQL et catalogue (lecture seule)

Comptes : 16 (2 ADMIN, 9 CLIENT, 4 SUPPLIER, 1 TECHNICAL). Équipements : 10. Catégories : 14. Annonces Market : 5 (4 publiées, 1 soumise). Demandes publiques : 14. Notifications : 29. Webhooks : 0. Sessions : 25.

* Relations : les 10 engins pointent tous vers une catégorie existante et un compte `SUPPLIER` existant. Aucune photo cassée sur les pages publiques (navigateur headless).
* **Données inventées en production** — créées par `CatalogSeeder` à chaque démarrage :
  * 2 « fournisseurs vitrine » `u-sup-1` (« BTP CI SARL », contact@btpci.ci) et `u-sup-2` (« Afrique Matériel », contact@afriquemateriel.ci), sans mot de passe ;
  * 3 « clients vitrine » `u-cli-v1..3` (@exemple.invalid), sans mot de passe ;
  * 8 engins `eq-1`…`eq-8` — dont les **4 seuls engins publiés** du catalogue public ;
  * 5 annonces Market `sale-1`…`sale-5` (les 4 annonces publiées) ;
  * 7 avis et 8 « j'aime » présentés comme ceux de vrais clients.
  Les prix de vitrine ont été saisis « par jour » alors que le site affiche « / heure » : 250 000 FCFA/heure pour une pelle.
* Le seeder ne crée **aucun administrateur** (l'admin initial vient de `VOLTA_ADMIN_*` et seulement si aucun admin n'existe) — conforme.
* Mais il **recrée à chaque démarrage** tout identifiant manquant : un engin de vitrine supprimé par l'administration revenait au déploiement suivant.
* L'équipe s'est déjà fait piéger : une inspection réelle (12/11) a été assignée à un vrai technicien sur un engin de vitrine (Caterpillar 6015B).
* Les vrais engins (`eq-64e5b869` UNPUBLISHED, `eq-9b82b12e` PENDING_INSPECTION) appartiennent à de vrais fournisseurs.

**Correction (1.0.10)** : le catalogue de présentation est désormais opt-in (`volta.seed.catalog`, défaut = valeur de `volta.seed.demo`, donc **coupé en production** où `VOLTA_SEED_DEMO=false`). Vérifié sur une copie isolée de la base de prod : démarrage sans aucune écriture de vitrine, catalogue public identique octet pour octet à la prod. Les données déjà présentes **ne sont pas supprimées** (aucune écriture en base) : voir le SQL proposé au §10.

## 4. Frontend (navigateur headless, prod en lecture seule)

21 parcours × 2 formats (1366 px et 390 px), toute requête autre que GET/HEAD bloquée :

* Accueil, market, fiche engin, fiche annonce, connexion, inscription, recrutement, collaborons, gold, accompagnement, suivi : OK, aucune erreur JS, aucune image cassée, **aucun débordement horizontal sur mobile**.
* `/catalogue`, les 8 parcours `/demande/*`, `/proposer-un-engin`, `/admin`, `/client` → redirigent bien vers `/connexion` sans compte.
* 404 : page « Page introuvable » rendue (statut HTTP 200, normal pour une SPA).
* Défauts relevés : **titre d'onglet identique sur toutes les pages** (corrigé : un titre par écran, utile aussi pour GA4) ; **aucun en-tête de sécurité** (corrigé, §7).
* Remarque : `/equipment/:id` reste consultable sans compte alors que `/catalogue` l'exige — choix produit à confirmer (pratique pour les liens partagés).

## 5. Backend : autorisations et données personnelles

Vérifié par lecture de `SecurityConfig` et des services, puis par requêtes GET anonymes sur la prod :

* Tous les endpoints `/api/admin/**`, `/api/users`, `/api/audit`, `/api/opportunities`, `/api/notifications`, `/uploads/inspections/**`, `/api/equipment/*/price-floor` répondent **401** sans session.
* Endpoints publics (`/api/equipment`, `/api/categories`, `/api/market/listings[/id]`, avis, likes, `/api/public/societe`) : aucune coordonnée personnelle (pas d'email, téléphone ni nom de client ; le prix plancher est `@JsonIgnore` ; les avis ne montrent que note, commentaire, date). Le suivi public exige référence + secret.
* `/actuator` : seul `health` est exposé, sans détails.

Défauts trouvés et corrigés :

| Gravité | Défaut | Correction |
|---|---|---|
| **Critique** | `/api/webhooks` (lister, créer, supprimer, tester) n'était protégé que par `anyRequest().authenticated()` : **tout compte**, y compris un client inscrit en 2 minutes, pouvait s'abonner à tous les événements vers sa propre URL (et faire appeler n'importe quelle URL par le serveur), ou supprimer les abonnements. 0 webhook en base : pas d'exploitation constatée. | Réservé au rôle ADMIN ; URL validée (http/https avec hôte). |
| Haute | Notifications fournisseur/client **diffusées à tout le rôle** : chaque fournisseur lisait les réservations, devis, refus, anomalies des autres ; chaque client les confirmations/annulations d'autrui. | Notifications adressées nommément (`userId`) ; la liste ne renvoie que les siennes + les diffusions de rôle (filtrage en base). |
| Moyenne | Connexion sans limite d'essais (mot de passe de 6 caractères, identifiant = numéro de téléphone). | 10 échecs / 15 min par identifiant → 429, même avec le bon mot de passe ; un succès remet à zéro. |
| Basse | Format d'email non vérifié (inscription, demandes publiques). | Forme minimale `x@y.z` exigée. |

Points relevés, non modifiés (décisions produit) : l'inscription libre en rôle `TECHNICAL` (un technicien auto-inscrit voit tous les engins, brouillons compris, mais seulement ses propres inspections) ; les fichiers `/uploads/inspections/**` sont lisibles par tout SUPPLIER/TECHNICAL connaissant l'UUID (non devinable).

## 6. Notifications

Existant : notifications in-app en base (table `notifications`, lues par `/api/notifications` et par le script de sons `/sons/volta-sons.js`), un seul e-mail (envoi du contrat), **désactivé** faute de SMTP. Aucune intégration Telegram (donc rien ajouté).

| Événement | Avant | Après |
|---|---|---|
| Nouvelle demande publique | ADMIN in-app | + e-mail d'alerte interne (référence, type, objet — **sans** coordonnées du déposant) si SMTP configuré |
| Nouvelle inscription fournisseur / technique / entreprise | **rien** | ADMIN in-app « Nouvelle inscription fournisseur : <raison sociale> » + e-mail d'alerte interne |
| Demande transmise à un fournisseur | tous les fournisseurs | le seul fournisseur destinataire |
| Proposition envoyée au client | ADMIN seulement | + le client (s'il a un compte) |
| Demande clôturée par VOLTA | rien | le client (s'il a un compte) |
| Réservation qualifiée / confirmée / annulée | tous les fournisseurs / tous les clients | le fournisseur et le client concernés |
| Engin refusé, corrections, référencé, publié, dépublié, retrait pour indisponibilité, anomalies | tous les fournisseurs | le propriétaire |
| Devis (prise en charge, validation, refus, nouveau devis, accepté, refusé) | tout le rôle | le client / fournisseur concerné |
| Validation, suspension, levée de suspension d'un compte | **rien** | l'intéressé |
| Annonce Market publiée / renvoyée / vendue | tous les fournisseurs | le vendeur |

Les e-mails d'alerte partent dans un fil séparé (jamais bloquants), uniquement vers l'adresse interne `VOLTA_MAIL_ALERTES` (défaut : `VOLTA_MAIL_GENERAL`), jamais vers un client : pas d'envoi en masse possible.
**Attention** : le `docker-compose.prod.yml` de `/opt/volta` ne transmet **pas** `SMTP_*` au backend ; remplir le `.env` ne suffit pas. Le compose du dépôt est corrigé (transmission `SMTP_*`, `VOLTA_MAIL_ALERTES`, `VOLTA_SOCIETE_*`) — à reporter à la main sur le VPS lors d'un déploiement. Les variables `BREVO_*` de `.env.prod.example` ne sont lues par aucun code (le backend parle SMTP : utiliser le relais SMTP de Brevo).

Les 10 anciennes notifications diffusées à SUPPLIER/TECHNICAL restent visibles de tous les comptes du rôle (aucune écriture en base) — SQL optionnel au §10.

## 7. Sécurité HTTP

Avant : **aucun** en-tête de sécurité (ni CSP, ni nosniff, ni X-Frame-Options), version nginx annoncée.
Après (`nginx/security-headers.conf`, inclus dans chaque `location` qui pose un `add_header`, sinon nginx les perd) : `Content-Security-Policy` stricte (`script-src 'self'` + googletagmanager ; pas de `unsafe-eval` — vérifié qu'aucun bundle n'utilise `eval`/`new Function`), `X-Content-Type-Options`, `X-Frame-Options: SAMEORIGIN`, `Referrer-Policy`, `Permissions-Policy`, `Strict-Transport-Security` (6 mois, sans includeSubDomains), `server_tokens off`.
Testé sans aucune violation CSP : pages publiques, inscription, connexion, console admin, espace fournisseur, **téléchargement du contrat PDF** (jsPDF), et avec le script de sons de prod monté.
CORS : liste stricte `SITE_ORIGIN` (www + apex), `allowCredentials` — conforme ; une même origine derrière nginx, donc CORS ne sert qu'en secours.

## 8. Google Analytics 4

**Aucun identifiant GA4 n'existe** (ni dans le code, ni dans l'environnement) : aucun n'a été inventé.
Module prêt (`src/lib/analytics.ts`, `ConsentBanner`, `AnalyticsRouteTracker`) :

* activé **uniquement** si l'image est construite avec `--build-arg VITE_GA4_ID=G-XXXXXXXXXX` ; sans identifiant : aucun script, aucun cookie, aucune bannière ;
* bannière de consentement ; **rien n'est chargé avant « Accepter »** ; « Refuser » = rien ; lien « Mesure d'audience » dans le pied de page pour revenir sur son choix (le retrait coupe la mesure et efface les cookies `_ga`) ;
* `page_view` à chaque changement de route SPA, adresse réduite au chemin **sans paramètres** (le lien de suivi porte un secret), identifiants des espaces privés remplacés par `:id` ;
* événements : `view_item` (fiche engin, annonce Market), `search` (catalogue, après 1 s sans frappe ; un terme ressemblant à un email ou un numéro n'est jamais envoyé), `sign_up` (méthode + type de compte), `login` (méthode), `generate_lead` (type de parcours : `fleet_need`, `buy_parts`, `market_offer`, `quote_request`, `rental_request`…) ;
* jamais d'email, nom, téléphone, référence de demande ni jeton ; signaux Google et personnalisation publicitaire désactivés.

Vérifié en headless sur une image de test (`G-TESTAUDIT1`, requêtes Google interceptées) : 0 requête Google avant choix, 0 après refus, gtag.js chargé après accord, tous les événements émis, et **aucune** donnée personnelle dans `dataLayer` (téléphone, nom, emails, jeton, référence : tous absents).

**Ce qui manque** : créer la propriété GA4 et son flux web (identifiant `G-…`), décider/valider le texte de la bannière (mentions légales / politique de confidentialité : il n'existe pas encore de page dédiée sur le site), puis reconstruire l'image du site avec `--build-arg VITE_GA4_ID=G-…`. La CSP autorise déjà les domaines Google nécessaires.

## 9. Tests et livrables

* Backend : **130 tests, 0 échec, 0 erreur** (`mvn -B test`), contre **115** au départ (tous verts). 15 nouveaux tests :
  `Audit1010HttpTest` (11 : webhooks × 4, notifications ciblées × 3 dont inscription signalée, validations email × 2, freinage de connexion × 2), `CatalogSeederDisabledTest` (2 : aucune donnée inventée ni admin en configuration prod), `LoginThrottleTest` (2).
* Frontend : `tsc -b && vite build` OK ; `oxlint` sur les fichiers modifiés : 0 avertissement.
* Test d'intégration isolé (réseau Docker temporaire, supprimé ensuite) : nouvelle image backend sur une **copie** de la base de prod (dump lu, restauré dans un Postgres jetable, puis effacé) + nouvelle image web : démarrage sans erreur, aucune donnée créée, `/api/equipment` et `/api/market/listings` identiques à la prod ; parcours headless public, inscription, demande « flotte », connexion admin, espace fournisseur, PDF.
* Images (non déployées) :
  * `ghcr.io/goat-worlds/volta-backend:1.0.10-audit`
  * `ghcr.io/goat-worlds/volta-frontend:1.0.10-audit` (sans GA4)
  * sauvegardes : `/opt/volta/images/volta-backend-1.0.10-audit.tar.gz`, `volta-frontend-1.0.10-audit.tar.gz`, et pour le retour arrière `volta-backend-1.0.9-pieces.tar.gz`, `volta-frontend-1.0.9-pieces.tar.gz`.
* Sources : branche `audit-1.0.10` ; série complète depuis `origin/main` dans `/opt/volta/src-patches-1.0.10/` (`git format-patch` + `volta-1.0.10-audit.bundle`).

## 10. Procédures

### Déploiement de 1.0.10-audit (à faire par un humain)

```sh
cd /opt/volta
# 0. Les images locales sont purgées chaque nuit à 04:22 si inutilisées : les recharger au besoin
docker image inspect ghcr.io/goat-worlds/volta-backend:1.0.10-audit >/dev/null 2>&1 \
  || gunzip -c images/volta-backend-1.0.10-audit.tar.gz | docker load
docker image inspect ghcr.io/goat-worlds/volta-frontend:1.0.10-audit >/dev/null 2>&1 \
  || gunzip -c images/volta-frontend-1.0.10-audit.tar.gz | docker load
# 1. Sauvegarde
docker exec volta-db pg_dump -U volta -d volta > backups/volta-avant-1.0.10-audit-$(date +%Y%m%d-%H%M).sql
cp .env .env.bak-avant-1.0.10-audit
# 2. Version
sed -i 's/^VOLTA_WEB_VERSION=.*/VOLTA_WEB_VERSION=1.0.10-audit/; s/^VOLTA_BACKEND_VERSION=.*/VOLTA_BACKEND_VERSION=1.0.10-audit/' .env
# 3. (facultatif) reporter du compose du dépôt la transmission SMTP_* / VOLTA_MAIL_ALERTES / VOLTA_SOCIETE_*
# 4. Relance des deux services (la base n'est pas touchée)
docker compose -f docker-compose.prod.yml up -d backend web
# 5. Vérifications
docker ps --filter name=volta              # healthy après ~1 min pour le backend
curl -sI https://www.voltaci.com/ | grep -i content-security-policy
curl -s -o /dev/null -w '%{http_code}\n' https://www.voltaci.com/api/webhooks   # 401
docker logs volta-backend 2>&1 | grep "Catalogue de présentation désactivé"
```

Aucune modification de schéma (aucune entité changée) : `ddl-auto=update` n'ajoute rien.

### Retour arrière

```sh
cd /opt/volta
gunzip -c images/volta-backend-1.0.9-pieces.tar.gz | docker load    # si purgée
gunzip -c images/volta-frontend-1.0.9-pieces.tar.gz | docker load
cp .env.bak-avant-1.0.10-audit .env
docker compose -f docker-compose.prod.yml up -d backend web
```

Restauration complète de la base (seulement en cas de besoin réel ; écrase les données postérieures au dump) :

```sh
docker compose -f docker-compose.prod.yml stop backend
docker exec -i volta-db psql -U volta -d postgres -c "DROP DATABASE volta" -c "CREATE DATABASE volta OWNER volta"
docker exec -i volta-db psql -U volta -d volta < backups/volta-avant-1.0.10-audit-AAAAMMJJ-HHMM.sql
docker compose -f docker-compose.prod.yml start backend
```

### SQL proposé, NON exécuté (décision du propriétaire)

Retirer la vitrine inventée (à faire **après** le déploiement de 1.0.10, sinon le seeder la recrée ; dump préalable obligatoire) :

```sql
BEGIN;
DELETE FROM equipment_likes   WHERE id LIKE 'lk-%' AND client_id LIKE 'u-cli-v%';
DELETE FROM equipment_reviews WHERE client_id LIKE 'u-cli-v%';
DELETE FROM sale_listings     WHERE id IN ('sale-1','sale-2','sale-3','sale-4','sale-5');
-- engins : au 21/11, 0 réservation et 0 demande de devis s'y rattachent, mais
-- 1 inspection (mission « Caterpillar 6015B » assignée le 12/11 à un vrai
-- technicien) porte sur un engin de vitrine : la clore/supprimer d'abord.
-- SELECT id, equipment_id, status FROM inspections WHERE equipment_id LIKE 'eq-_';
DELETE FROM equipment         WHERE id IN ('eq-1','eq-2','eq-3','eq-4','eq-5','eq-6','eq-7','eq-8');
DELETE FROM app_users         WHERE id IN ('u-sup-1','u-sup-2','u-cli-v1','u-cli-v2','u-cli-v3') AND password_hash IS NULL;
-- anciennes notifications diffusées à tout le rôle
DELETE FROM notifications     WHERE user_id IS NULL AND role IN ('SUPPLIER','TECHNICAL','CLIENT');
COMMIT;
```

Conséquence : le catalogue public et Market seront vides tant que de vrais engins ne sont pas publiés.

## 11. Tâches restantes

1. Pousser `audit-1.0.10` (et les 5 commits 1.0.9 qu'elle contient) sur GitHub depuis un poste ayant accès, faire construire les images par la CI, puis retirer `VOLTA_WEB_VERSION`/`VOLTA_BACKEND_VERSION` du `.env`.
2. Déployer 1.0.10-audit (procédure ci-dessus) — décision humaine.
3. Décider du sort de la vitrine inventée (SQL ci-dessus) et des prix « / heure ».
4. Mettre en place une **sauvegarde automatique** quotidienne (`pg_dump` + volume `volta-uploads`) avec copie hors VPS.
5. Fermer `8080` (ou le lier à 127.0.0.1) et restreindre `3000` (Dokploy).
6. Configurer SMTP (et l'ajouter au compose de `/opt/volta`) pour activer contrats par e-mail et alertes internes.
7. GA4 : créer la propriété, ajouter une page « confidentialité », reconstruire avec `VITE_GA4_ID`.
8. Passer `DDL_AUTO` à `validate` une fois le schéma stabilisé (recommandation déjà écrite dans le compose).
9. Trancher l'inscription libre en rôle `TECHNICAL`.
