# VOLTA sur téléphone et sur PC

Un seul code d'interface (`src/`), trois sorties :

| Sortie | Comment | Serveur appelé |
|---|---|---|
| Site, PC et mobile | `npm run build`, image Docker | `/api`, même origine |
| Application installée depuis le navigateur | bouton « Télécharger l'application » du site | idem |
| Application Android et iOS | `npm run build:mobile` (Capacitor) | `VITE_API_URL` dans `.env.mobile` |

## Construire

- **Android** : le workflow « Application mobile » dépose un APK d'essai dans ses
  artefacts. En local : JDK 21 et SDK Android 36, puis
  `npm run build:mobile && cd android && ./gradlew assembleDebug`.
- **iOS** : un Mac avec Xcode, puis `npm run build:mobile && npx cap open ios`.

## Publier sur les stores

Il faut ce que seul VOLTA possède : un compte Google Play Console et une clé de
signature Android, un compte Apple Developer. La clé Android se garde hors du
dépôt ; perdue, l'application ne peut plus être mise à jour.

## Ce qui diffère dans l'application (`src/native/`)

- `platform.ts` : adresse complète du serveur et des fichiers `/uploads/…` ;
- `saveFile.ts` : les PDF passent par la feuille de partage du téléphone ;
- `bootstrap.ts` : bouton retour d'Android, écran de lancement ;
- pas de service worker ni de bouton d'installation.

Le serveur autorise les origines `https://localhost` et `capacitor://localhost`
(`SecurityConfig`).
