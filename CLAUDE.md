# Cadre

Appli libre qui remplace celle de Frameo sur un cadre photo Android bas de gamme : photos de la carte SD, horloges à plat
et en 3D, météo, prochains trains, pages web, flux d'images. Réglable sur l'écran tactile ou depuis un téléphone. Sans root,
sans compte, sans serveur extérieur.

**Le cadre et le téléphone, rien entre les deux** : c'est le but du projet. Une nouvelle fonction doit marcher sans PC allumé
ni page à héberger, et apparaître dans le menu qui s'ouvre quand on touche l'écran.

Réponds, commente et documente en **français**, en tutoyant. Les identifiants du code sont en anglais.

## Vérifier son travail

```bash
./gradlew check                    # tests Kotlin + lint : à lancer après toute modification de core/ ou app/
./gradlew assembleRelease          # APK : app/build/outputs/apk/release/app-release.apk
npm test --prefix renderer         # rendu distant (npm ci --prefix renderer la première fois)
node --test tools/*.test.mjs       # outil ADB sur un cadre simulé, et préparation des versions publiées
./gradlew :core:devServer          # télécommande dans un navigateur du PC, avec un faux cadre
```

Compiler demande le SDK Android (`ANDROID_HOME`). Dans le cloud, l'environnement « Frameo » l'installe tout seul ; sur un
PC, c'est Android Studio. Une session cloud ne voit pas le cadre branché en USB : l'installation se fait depuis le PC.

Pour un changement visible, ne te contente pas des tests : regarde le résultat. Les captures d'écran des horloges, de la
météo et des menus sont produites par les tests dans `app/build/captures/`. Pour les horloges 3D, le démarrage, la carte SD,
le flux, la veille ou l'installation, essaie sur un Android 8.1 émulé : skill `essayer-sur-android`.

## Où se trouve quoi

- `core/` : logique pure, sans Android, donc testée sur le PC. Réglages (`config/`), défilement et allumage (`engine/`),
  serveur de la télécommande (`remote/`), lecture du flux (`stream/`), Open-Meteo (`weather/`), Île-de-France Mobilités
  (`trains/`), versions publiées (`update/`), formes en relief, ressorts et pictogrammes (`shape/`).
- `app/` : l'appli. `engine/Stage.kt` décide de ce qui est affiché, `scenes/` contient un fichier par type d'écran,
  `clock/` un fichier par cadran (`ClockFace` à plat, `SolidFace` en 3D), `gl/` la lumière et la caméra de la 3D, `ui/` le
  menu et les réglages tactiles, `update/` les mises à jour, `assets/remote/` la page du téléphone et les vignettes des cadrans.
- `renderer/` : facultatif. Serveur Node à lancer sur un PC : Chromium y fait tourner une page trop lourde pour le cadre, qui
  en reçoit des images. Les horloges n'en ont pas besoin.
- `tools/` : `cadre.mjs` installe par ADB, `emulateur.mjs` lance un Android 8.1 émulé, `publier.mjs` prépare chaque version que
  `.github/workflows/build.yml` publie.
- `docs/` : tutoriel, matériel, architecture, rendu distant.

## Matériel visé

Rockchip RK3326, Android 8.1 (API 27), environ 1 Go de RAM **dont un tiers de libre**, 1280 × 800, WebView 106.
minSdk 23, targetSdk 28 volontaire (accès direct à la carte SD). Détails et incertitudes : @docs/appareil.md

## Règles à ne pas enfreindre

- **Jamais de root**, rien dans `/system`. Tout doit pouvoir être annulé par `node tools/cadre.mjs restaurer`.
- **La mémoire d'abord.** Une seule scène vivante à la fois. Tout ce qu'une scène crée est libéré dans `stop()`. Pas
  d'allocation dans `onDraw` ni par image. Pas de nouvelle bibliothèque dans `app/` : ni AndroidX, ni Compose, ni
  coroutines. S'il en faut vraiment une, demande d'abord.
- **Un réglage = un `Field`.** Déclaré une fois, il apparaît sur le cadre et sur le téléphone. N'écris jamais de
  formulaire à la main.
- **La 3D passe par `gl/`, pas par three.js.** Mesuré : dans le navigateur intégré, three.js prend dix fois plus de mémoire et
  de processeur (`docs/architecture.md`). Rien n'est dessiné tant que rien ne bouge.
- **Aucun service tiers**, sauf Open-Meteo pour la météo, Île-de-France Mobilités pour les trains et GitHub pour les mises à
  jour. Rien ne doit sortir du réseau local sans être demandé.
- **`main` part sur le cadre.** Tout ce qui y arrive est publié, et installé par le cadre dans la demi-heure, parfois sans que
  personne ne le regarde. N'y mets que ce qui a passé tous les contrôles.
- **Le dépôt est public.** Jamais de photo personnelle, d'adresse IP réelle, de code de télécommande ni de clé.

## Pièges connus

- `core/` et `app/` sont compilés pour Java 8. `java.time` n'existe qu'à partir d'Android 8 : utilise `Calendar`.
- Protège tout appel récent par `Build.VERSION.SDK_INT`. Lint le vérifie.
- Une valeur de réglage invalide est ignorée et l'ancienne reste : `Field.parse` renvoie `null`, sans lever d'erreur.
- `pm disable-user` n'est écrit sur le disque qu'après 10 s. Redémarrer avant l'annule.
- Désactiver Frameo peut supprimer le Wi-Fi que Frameo avait enregistré.
- Écran noir (`BLACK`, sensible au doigt) et écran coupé (`NIGHT_OFF`, qui exige peut-être le bouton du cadre) sont deux choses.
  L'appli ne coupe l'écran que si on l'a demandé.
- Le numéro de version est l'heure du dernier commit : n'y touche pas à la main. Sans nouveau commit, une appli modifiée garde
  le même numéro, et une version plus récente publiée sur GitHub la remplacera.
- Une appli « propriétaire de l'appareil » (`automatiser`) ne peut pas être désinstallée : `restaurer` lui reprend ce rôle d'abord.
- Si l'écran d'accueil plante, Android oublie son choix et redemande lequel utiliser : `CrashLog` note l'erreur et quitte
  donc l'appli sans le lui signaler.
- Pour remplacer l'appli, Android la ferme, et peut ressortir l'écran d'accueil d'avant (Frameo) : `ReplacedReceiver` la remet
  devant.
- `StreamPlayer` coupe après 30 s sans image. Le serveur de rendu répète donc la dernière toutes les 10 s.
- La puce graphique du cadre calcule les couleurs avec une dizaine de bits, celle d'un PC non : un `mediump` trop juste ne se
  voit que sur le cadre. Garde des valeurs proches de 1 dans les programmes de `gl/`.
- Île-de-France Mobilités : 1 000 demandes par jour et par clé, d'où une seule réponse partagée entre les écrans. Le site n'accepte
  que TLS 1.3, qu'Android ne parle qu'à partir de sa version 10 : sur le cadre, c'est le navigateur intégré qui demande
  (`net/Browser.kt`). Depuis le cloud, son pare-feu répond 403 en `text/html` à l'appli, et souvent à un navigateur, mais pas à
  `curl` : c'est `Trouble.ROBOT`, à ne pas contourner en déguisant l'appli. Essaie avec une réponse enregistrée, servie par un
  petit serveur local.
- Un temps cumulé dans un `Float` perd sa précision en quelques jours, et l'horloge tourne des mois : ramène-le à zéro à un
  moment où cela ne se voit pas (`Camera`, `BlocksFace`).
- La couleur, la taille et les polices des cadrans dépendent de la vraie police Roboto d'Android : juge-les sur une
  capture, pas sur le code.

## Git

Messages de commit en français, à l'impératif, une idée par commit. Leur titre s'affiche sur le cadre, dans ce qu'apporte une
nouvelle version : écris-le pour quelqu'un qui ne programme pas. Ne pousse pas sur `main` sans qu'on te le demande.
