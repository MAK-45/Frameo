# Architecture

## Vue d'ensemble

```
 Carte SD ─────► PhotoLibrary ─┐
 Open-Meteo ───► WeatherRepository ─┤
                                    ├──► Stage ──► une seule Scene à l'écran
 Écran tactile ► Panels ───► ConfigStore ─┘        (photos, horloge, météo, page web, flux)
                                 ▲
 Téléphone ──► HttpServer ► RemoteApi        PC : renderer/ ──images──► StreamScene
```

- **`ConfigStore`** garde tous les réglages dans un fichier JSON. Toute modification, d'où qu'elle vienne, passe par
  `update()` : elle est validée, écrite sans risque de fichier à moitié écrit, puis annoncée.
- **`Stage`** écoute ces annonces, l'heure, les photos et la météo. À chaque fois il recalcule ce qui devrait être affiché,
  et ne change l'écran que si le résultat diffère.
- **`Scene`** est ce qui est affiché. Une seule existe à la fois : créée quand son écran arrive, détruite quand il part.

## Pourquoi ces choix

**Une appli Android ordinaire, pas une page web en plein écran.** Le navigateur intégré coûte plus de 100 Mo à lui seul.
Des vues Android dessinées à la main tiennent dans une fraction de ça, sur un appareil qui a environ 340 Mo de libres.

**Aucune bibliothèque dans l'appli.** Ni AndroidX, ni Compose. L'APK reste minuscule, démarre vite, et rien ne se périme.

**Une page web pour le téléphone, servie par le cadre.** Rien à installer, elle marche sur iPhone comme sur Android, et se
met à jour avec le cadre. « Ajouter à l'écran d'accueil » en fait une icône comme une autre.

**Des réglages décrits, pas programmés.** Un `Field` dit qu'il existe un curseur « Luminosité » de 5 à 100. L'écran
tactile et la page du téléphone fabriquent leur formulaire à partir de là. Ajouter un réglage est une ligne.

**Du MJPEG pour le rendu distant.** Une suite d'images JPEG : n'importe quel navigateur l'affiche, les caméras IP le parlent,
et une image perdue ne gâche pas les suivantes. Le prix est un débit plus élevé qu'une vraie vidéo. Un flux H.264, que le
processeur vidéo du cadre décoderait seul, serait l'étape suivante si 15 images par seconde ne suffisent plus.

**`targetSdk 28`.** À partir de 29, Android interdit de lire librement la carte SD. L'appli ne passe pas par le Play Store :
rien n'oblige à monter plus haut.

## Mémoire

Mémoire totale de l'appli, mesurée sur un Android 8.1 émulé :

| Écran | Mesure | |
|---|---|---|
| Horloges | 15 Mo | Dessinées au trait, aucune image. Redessinées une fois par minute. La météo suit le même principe |
| Photos | 24 Mo | Deux images à la taille de l'écran, réutilisées sans fin. La photo d'origine n'est jamais chargée entière |
| Flux distant | 22 Mo | Trois tampons compressés et une image, réutilisés. Une image en retard est sautée |
| Page web | environ 150 Mo | Navigateur compris. Détruite dès qu'on quitte l'écran, mais l'appli garde ensuite une trentaine de Mo de plus. Si Android tue la page faute de mémoire, l'appli survit et le dit |

## Robustesse

- **Plantage** : l'erreur est notée, visible dans « Infos », et l'appli redémarre aussitôt.
- **Plantages répétés** : après 4 démarrages en 3 minutes, `StartGuard` passe en mode sans échec. Seule une horloge
  s'affiche, le menu et la télécommande restent accessibles pour retirer l'écran fautif.
- **Photo illisible ou coupée** pendant la copie : sautée.
- **Coupure de courant** : les réglages sont écrits à côté puis renommés. Un fichier abîmé est mis de côté.
- **Heure** : le cadre n'a pas de pile. Quand il récupère l'heure sur Internet, tout est recalculé.
- **Réseau** : la météo, les pages et les flux réessaient tout seuls, de plus en plus rarement.

## Télécommande

`HttpServer` est un petit serveur maison : 4 threads, requêtes bornées en taille et en temps. L'API demande un code à 6
chiffres tiré au hasard à la première utilisation, et ralentit après plusieurs essais ratés.

| Route | |
|---|---|
| `GET /api/state` | Ce qui est affiché, photos trouvées, mémoire, dernière erreur |
| `GET /api/schema` | Description de tous les réglages et types d'écran |
| `GET /api/config`, `PATCH /api/config` | Lire et modifier, partiellement |
| `POST /api/action` | `next`, `previous`, `pause`, `resume`, `wake`, `leaveSafeMode` |
| `GET /api/preview.jpg` | Capture de ce que montre le cadre |
| `GET /api/folders`, `GET /api/places?q=` | Dossiers de la carte, recherche de ville |

Exemple, depuis un PC du réseau :

```bash
curl -X PATCH -H "X-Pin: 123456" -d '{"display":{"brightness":40}}' http://192.168.1.50:8080/api/config
```

La liaison n'est pas chiffrée : elle est prévue pour ton réseau local. N'ouvre pas ce port sur Internet.

## Clé de signature

Les APK sont signés avec `app/cle-dev.keystore`, une clé **publique** : celui de GitHub et ceux que tu compiles sont
interchangeables. En contrepartie, elle ne protège pas d'une fausse mise à jour, même s'il faudrait déjà avoir accès au
cadre pour l'installer. Pour utiliser ta propre clé, à la racine du dépôt :

```bash
keytool -genkeypair -keystore ma-cle.jks -alias cadre -keyalg RSA -keysize 2048 -validity 10000
```

Puis crée `keystore.properties` :

```
fichier=ma-cle.jks
motDePasse=celui que tu viens de choisir
alias=cadre
```

Git ignore ces deux fichiers : garde-en une copie ailleurs. Android refuse de remplacer une appli par une autre signature,
il faut donc désinstaller l'ancienne une fois, et ses réglages sont perdus.
