# Installer l'appli sur ton cadre

Compte une demi-heure la première fois. Tout se fait par le câble USB, sans root, et tout peut être annulé
([revenir en arrière](#revenir-en-arrière)). Tu peux t'arrêter après l'étape 6 : Frameo reste alors installée et utilisable.

## Ce qu'il te faut

- Un PC sous Windows, macOS ou Linux.
- Un **câble USB qui transporte les données**, avec côté PC une prise USB-A, la grande rectangulaire. C'est la première
  cause d'échec : beaucoup de câbles fournis avec des appareils ne font que charger.
- Une carte micro-SD de 32 Go au plus.
- [Node.js](https://nodejs.org), version 20 ou plus.
- Ce dépôt sur ton PC : bouton vert « Code », puis « Download ZIP », ou `git clone`.

## 1. Préparer la carte SD

1. Formate-la en **FAT32**.
2. Copie tes photos en **JPEG**, PNG ou WebP. Des dossiers sont permis : tu pourras choisir lequel afficher.
3. Glisse-la dans la fente « TFCRAD » sous le pied du cadre.

Photos d'iPhone : elles sont souvent en HEIC, que ce cadre ne sait pas lire. Exporte-les en JPEG. Pour les prochaines,
choisis dans l'iPhone Réglages → Appareil photo → Formats → « Le plus compatible ».

## 2. Autoriser l'accès ADB sur le cadre

ADB est l'outil officiel d'Android pour commander un appareil depuis un PC. Frameo l'autorise dans ses réglages.

1. Sur le cadre, dans l'appli Frameo : Paramètres → À propos → **Programme bêta**. Active-le.
2. Une ligne **Accès ADB** apparaît. Active-la.

Branche ensuite le cadre au PC avec le câble USB, en gardant son alimentation branchée.

## 3. Installer ADB sur le PC

1. Télécharge [SDK Platform-Tools](https://developer.android.com/tools/releases/platform-tools), le paquet officiel de Google.
2. Décompresse-le à la racine de ce dépôt. Tu dois obtenir un dossier `platform-tools` à côté de `README.md`.

**Sous Windows**, il faut aussi un pilote :

1. Télécharge et décompresse [Google USB Driver](https://developer.android.com/studio/run/win-usb).
2. Ouvre le Gestionnaire de périphériques. Le cadre y apparaît avec un point d'exclamation, sous un nom comme « Android »
   ou « RAM ».
3. Clic droit → Mettre à jour le pilote → Parcourir mon ordinateur → choisis le dossier `usb_driver`.

## 4. Vérifier le cadre

Ouvre un terminal dans le dossier du dépôt et lance :

```bash
node tools/cadre.mjs identifier
```

Tu devrais voir quelque chose comme ceci :

```
Android             8.1.0 (API 27)
Modèle              rockchip RAM
Processeur          rk3326, arm64-v8a
Mémoire             982 Mo, dont 341 Mo libres
Écran               1280x800, densité 160
…
Compatible. Étape suivante : node tools/cadre.mjs installer
```

Si le cadre demande d'autoriser ce PC, coche « Toujours autoriser » et accepte. Si rien n'est détecté, la commande te dit
quoi vérifier.

## 5. Récupérer l'appli

Le plus simple : connecte-toi à GitHub, puis sur la page du dépôt, onglet **Actions**, ouvre la dernière exécution réussie
de « Build ». Télécharge `cadre-apk` en bas de page, décompresse-le, et place `cadre.apk` à la racine du dépôt.

Pour la compiler toi-même, il faut un JDK 17 ou plus et le SDK Android, que
[Android Studio](https://developer.android.com/studio) installe pour toi :

```bash
./gradlew assembleRelease
```

## 6. Installer

```bash
node tools/cadre.mjs installer
```

La commande note d'abord l'état d'origine du cadre, puis installe l'appli, en fait l'écran d'accueil, et vérifie qu'elle
tourne. Débranche ensuite le câble USB et redémarre le cadre : l'appli doit se lancer toute seule.

La première fois, Android peut afficher un message sur l'« affichage en plein écran » : touche OK, il ne reviendra pas.

**Prise en main**

- **Touche l'écran** : le menu s'ouvre par-dessus ce qui est affiché. Touche un mode (Horloge, Photos, Trains…) pour le
  garder à l'écran, ou « Défilement » pour les voir passer à tour de rôle. Les modes en gris sont encore à ajouter.
- **Touche une seconde fois le mode choisi** : tu arrives droit dans ses réglages.
- **Choisis ton horloge** dans la rangée d'images du menu. Le résultat apparaît aussitôt derrière.
- **Glisse à gauche ou à droite** : photo suivante ou précédente. Sur une horloge choisie dans le menu, c'est le cadran qui
  change.
- **Réglages** : ordonne ou supprime des écrans, choisis ta ville pour la météo, l'heure à laquelle l'écran s'éteint…

Le menu se referme tout seul après 20 secondes, ou si tu touches l'image au-dessus.

**Depuis ton téléphone**

1. Sur le cadre, touche l'écran puis « Téléphone ». Un QR code s'affiche.
2. Scanne-le avec l'appareil photo du téléphone, connecté au même Wi-Fi. La page montre ce qu'affiche le cadre, puis les
   mêmes modes que son menu.
3. Touche « Horloge » : ses réglages apparaissent dessous (cadran, couleur, ambiance, secondes…). L'image du haut suit
   chaque changement.
4. Dans le navigateur, menu → « Ajouter à l'écran d'accueil » : la télécommande devient une icône comme une autre.

La télécommande ne passe pas par Internet : le téléphone parle directement au cadre, et le code du QR empêche les autres
appareils du réseau d'y toucher.

Profites-en pour demander à ta box une **adresse fixe** pour le cadre (réglage « bail DHCP statique ») : l'icône du
téléphone restera valable.

## 7. Remplacer Frameo

À faire seulement quand tout te convient. Tant que Frameo est active, elle occupe de la mémoire et peut repasser au
premier plan.

```bash
node tools/cadre.mjs remplacer
```

Frameo est désactivée, pas supprimée. **Le Wi-Fi qu'elle avait enregistré peut disparaître avec elle** : garde le mot de
passe sous la main. Si c'est le cas, la commande ouvre les réglages Wi-Fi sur le cadre. Attends qu'elle soit terminée
avant de débrancher quoi que ce soit.

## Choisir quand l'écran est allumé

Dans Réglages → **Allumage**, sur le cadre ou sur le téléphone :

| Réglage | Au départ | |
|---|---|---|
| Si personne n'y touche | Reste allumé | Ou s'éteint après 30 minutes, 1, 2 ou 4 heures |
| S'éteint à heures fixes | Non | De 23 h à 7 h, par exemple. Le week-end peut avoir ses propres heures |
| Pendant ces heures | Écran noir | Ou une horloge discrète, ou l'écran coupé |

**Écran noir : un doigt suffit à le rallumer.** Pendant les heures fixes, il reste alors allumé 2 minutes. Dans une pièce
sombre, un écran noir peut garder une très légère lueur.

**Écran coupé** : plus aucune lumière, mais certains cadres ne réagissent alors plus au doigt. Essaie le tien en plein jour,
le téléphone sous la main : sa page a un bouton « Rallumer ». L'écran revient de toute façon à l'heure prévue.

## Retrouver les réglages de la tablette

Touche l'écran, puis Réglages → **Tablette** : les réglages d'Android, le Wi-Fi, et Frameo tant que tu ne l'as pas remplacée
(étape 7). Un bouton « ← Retour au cadre » reste affiché en bas. Si tu l'oublies, le cadre revient tout seul après 10 minutes
sans contact, sauf depuis Frameo.

## Afficher tes prochains trains

L'écran « Trains » donne en temps réel les prochains départs de la ligne J entre deux gares, et dit pour chacun s'il est
direct. Les horaires viennent d'Île-de-France Mobilités, qui demande une clé gratuite.

1. Crée un compte sur [prim.iledefrance-mobilites.fr](https://prim.iledefrance-mobilites.fr), puis ouvre
   « Mes jetons d'authentification », onglet « API », et « Générer mon jeton ».
2. **Copie-le aussitôt** : il ne s'affiche en entier qu'une fois. En générer un autre annule le premier.
3. Sur la page du téléphone, touche « Trains » et colle-le dans « Clé Île-de-France Mobilités ». Les trains apparaissent.

Au départ, le trajet est Argenteuil → Paris Saint-Lazare. Toutes les gares de la ligne J sont proposées dans les réglages.
Pour le retour, ajoute un second écran « Trains » avec les gares inversées, et donne-lui un nom : inutile d'y recoller la clé.

**Au moment de partir**, touche l'écran, puis « Trains ». Les horaires restent 20 minutes, mis à jour chaque minute, puis
l'écran devient noir. En rentrant, pose un doigt dessus : les photos reviennent. Si les écrans défilaient, ils reprennent,
photos en premier. La durée et l'écran du retour se règlent dans l'écran Trains (« Reste à l'écran » et « Au réveil »), et
toucher l'écran relance les 20 minutes. Les trains ne défilent pas avec le reste, sauf si tu coches « Dans le défilement ».

- **Direct** : aucun arrêt entre tes deux gares. Sinon, les arrêts sont écrits sous le trajet.
- **Les minutes** sont arrondies vers le bas : mieux vaut attendre un peu que rater le train. L'heure est celle des gares,
  même si l'horloge du cadre est décalée.
- **La liste s'arrête à une heure** : au-delà, tous les trains ne sont pas encore annoncés.

| Le cadre écrit | |
|---|---|
| « refuse ta clé » | Colle-la à nouveau. Si tu en as généré une autre depuis, seule la dernière marche |
| « déjà servi à toutes les demandes » | 1 000 par jour et par clé. Le cadre en fait une par minute, seulement quand les trains sont à l'écran, et ralentit de lui-même s'il en reste peu : une autre appli se sert sans doute de la même clé |
| « prend le cadre pour un robot » | Le pare-feu d'Île-de-France Mobilités bloque le cadre, pas ta clé. Écris-leur à contact-prim@iledefrance-mobilites.fr. Le cadre réessaie toutes les 10 minutes |
| « Sans nouvelles depuis… » | Internet ou le service est en panne. Les derniers horaires reçus restent affichés |

## Mettre à jour

Récupère le nouvel `cadre.apk` et relance `node tools/cadre.mjs installer`. Tes réglages sont conservés.

## Revenir en arrière

```bash
node tools/cadre.mjs restaurer                  # Frameo revient, l'appli reste installée
node tools/cadre.mjs restaurer --desinstaller   # comme si rien ne s'était passé
```

En dernier recours, le bouton RESET sous le pied, ou la réinitialisation dans les réglages d'Android, remet le cadre à
neuf : rien n'a été modifié dans son système.

## En cas de problème

| Ce qui se passe | Quoi faire |
|---|---|
| « Aucun cadre détecté » | Change de câble, puis de prise USB. Sous Windows, vérifie le pilote |
| « N'a pas autorisé ce PC » | Désactive puis réactive « Accès ADB » sur le cadre, rebranche |
| Rien ne s'affiche, câble USB-C des deux côtés | Utilise un câble avec une prise USB-A côté PC |
| Frameo revient après un redémarrage | Relance `installer`, puis passe à l'étape 7 |
| « Insère une carte SD avec des photos » | Carte en FAT32 ? Photos en JPEG ? Le menu Réglages → Infos dit combien sont lues |
| Le téléphone ne trouve pas le cadre | Même Wi-Fi ? Le réseau « invité » d'une box isole souvent les appareils |
| Une horloge 3D saccade ou devient floue | Le cadre ne suit pas. Laisse « Mouvement » sur « Chaque minute » et les secondes éteintes, ou prends un cadran à plat. Réglages → Infos donne les images par seconde |
| Une horloge 3D est remplacée par une horloge toute simple | Le cadre n'a pas réussi à la dessiner. `node tools/cadre.mjs journal` dit pourquoi |
| Je suis coincé dans les réglages d'Android | Touche « ← Retour au cadre » en bas de l'écran, ou attends 10 minutes sans rien toucher |
| L'écran est noir | Pose un doigt dessus. S'il ne réagit pas, « Rallumer » sur la page du téléphone. Puis regarde Réglages → Allumage |
| L'appli n'affiche plus qu'une horloge | Elle a planté plusieurs fois de suite et s'est mise en sécurité. Le menu propose de reprendre, et Infos montre l'erreur |
| Comprendre une erreur | `node tools/cadre.mjs journal`, ou l'onglet Infos sur le téléphone |
