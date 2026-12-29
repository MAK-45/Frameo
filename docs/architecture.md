# Architecture

## Vue d'ensemble

```
 Carte SD ─────► PhotoLibrary ─┐
 Open-Meteo ───► WeatherRepository ─┤
                                    ├──► Stage ──► une seule Scene à l'écran
 Écran tactile ► Panels ───► ConfigStore ─┘        (photos, horloge, météo, trains, page web, flux)
                                 ▲
 Téléphone ──► HttpServer ► RemoteApi        PC : renderer/ ──images──► StreamScene
                         Île-de-France Mobilités ► TrainRepository ───► TrainsScene

 Branche main ► GitHub : tests, puis version publiée ──► Updater ──► Android remplace l'appli
```

- **`ConfigStore`** garde tous les réglages dans un fichier JSON. Toute modification, d'où qu'elle vienne, passe par
  `update()` : elle est validée, écrite sans risque de fichier à moitié écrit, puis annoncée.
- **`Stage`** écoute ces annonces, l'heure, les photos et la météo. À chaque fois il recalcule ce qui devrait être affiché,
  et ne change l'écran que si le résultat diffère.
- **`Scene`** est ce qui est affiché. Une seule existe à la fois : créée quand son écran arrive, détruite quand il part.
- **`Panels`** est le menu qui s'ouvre quand on touche l'écran. Il liste les écrans, puis les types d'écran encore jamais
  utilisés : une nouvelle fonction y apparaît d'elle-même.

## Pourquoi ces choix

**Une appli Android ordinaire, pas une page web en plein écran.** Le navigateur intégré coûte plus de 100 Mo à lui seul.
Des vues Android dessinées à la main tiennent dans une fraction de ça, sur un appareil qui a environ 340 Mo de libres.

**Des horloges 3D en OpenGL ES, pas en three.js.** three.js peut tourner sur le cadre, mais dans le navigateur intégré, et
c'est lui qui coûte cher. OpenGL ES est ce que three.js utilise en dessous : l'appli s'en sert directement. Mesures sur un Android
8.1 émulé, à comparer entre elles seulement :

| | Mémoire | Processeur |
|---|---|---|
| three.js, un seul cube immobile | 151 Mo | 4,5 % d'un cœur |
| three.js, mur de blocs en mouvement | 135 Mo | 74 % d'un cœur pour 4 images par seconde |
| OpenGL ES, « Blocs 3D » en mouvement continu | 12 Mo | 21 % d'un cœur pour 15 images par seconde |
| OpenGL ES, « Volets 3D », réglage d'origine | 13 Mo | 1,6 % d'un cœur, en moyenne sur une minute |

Les deux murs de blocs, à la même finesse, se ressemblent sans être identiques. L'ordre de grandeur ne laisse pas de doute :
environ dix fois moins de mémoire, et dix fois moins de processeur par image. Le travail de la puce graphique, lui, n'est pas
compté. Le prix est d'écrire les formes et la lumière soi-même : `core/shape/` et `app/gl/`.

**Aucune bibliothèque dans l'appli.** Ni AndroidX, ni Compose. L'APK reste minuscule, démarre vite, et rien ne se périme.

**Une page web pour le téléphone, servie par le cadre.** Rien à installer, elle marche sur iPhone comme sur Android, et se
met à jour avec le cadre. « Ajouter à l'écran d'accueil » en fait une icône comme une autre.

**Des réglages décrits, pas programmés.** Un `Field` dit qu'il existe un curseur « Luminosité » de 5 à 100. L'écran
tactile et la page du téléphone fabriquent leur formulaire à partir de là. Ajouter un réglage est une ligne. Un choix dont
les options ont une image devient une galerie, ou des pastilles si elles ont une couleur. `onlyIf` cache un réglage qui n'a
pas de sens avec les autres.

**Du MJPEG pour le rendu distant.** Une suite d'images JPEG : n'importe quel navigateur l'affiche, les caméras IP le parlent,
et une image perdue ne gâche pas les suivantes. Le prix est un débit plus élevé qu'une vraie vidéo. Un flux H.264, que le
processeur vidéo du cadre décoderait seul, serait l'étape suivante si 15 images par seconde ne suffisent plus.

**Les trains, en une demande pour toute la ligne.** Île-de-France Mobilités a aussi un service par gare, mais il ne dit pas
où les trains s'arrêtent ensuite : impossible d'y voir lesquels sont directs. Celui de la ligne entière le dit, en 400 Ko
réduits à 40 sur le réseau. Contrairement à la météo, rien n'est demandé tant que l'écran n'est pas affiché : la clé n'a
droit qu'à 1 000 demandes par jour. L'aller et le retour se servent de la même réponse. Et comme l'écran n'est que de passage
(`Screen.PASSING`), le cadre peut demander chaque minute sans craindre de manquer de demandes le soir.

**Les trains par le navigateur intégré, quand Android est trop vieux.** Île-de-France Mobilités n'accepte que TLS 1.3, la façon
la plus récente de chiffrer un échange, et Android ne la parle qu'à partir de sa version 10. Le navigateur intégré, lui, a son
propre chiffrement. L'appli s'adresse d'abord à Android puis, si les deux ne s'entendent pas, à `Browser` : il ouvre l'adresse
des horaires sans rien afficher, et l'appli lit le texte de la page. Il n'est créé qu'à ce moment-là, et disparaît avec l'écran.
Une page à nous pourrait aussi faire la demande, mais en deux fois : le navigateur commence par demander au site s'il le permet.
L'autre solution était d'embarquer une bibliothèque de chiffrement (Conscrypt) : moins de mémoire, mais plusieurs Mo de plus dans
l'APK, à tenir à jour nous-mêmes.

**Le pare-feu des trains, sans ruser.** Celui d'Île-de-France Mobilités juge chaque demande et en refuse certaines. Depuis le
cloud, il refuse presque toujours l'appli en son nom, et souvent le navigateur intégré, comme n'importe quel navigateur récent :
sans doute parce qu'il voit l'adresse d'un centre de données, et non celle d'une maison. L'appli ne se déguise pas, et ne répond
jamais à sa page de vérification, faite pour une personne. Elle le dit à l'écran, et redemande un peu plus tard.

**Un écran noir plutôt que coupé.** Une appli ordinaire ne peut pas éteindre l'écran, seulement cesser de le garder allumé.
Android le coupe alors une minute plus tard, et rien ne dit que ce cadre se réveille ensuite au doigt : l'aide de Frameo parle
d'un bouton, et d'un double appui sur certains modèles seulement. L'appli garde donc l'écran sous tension, tout noir, au
minimum de lumière, sans scène en mémoire ni minuteur à court terme. Couper pour de bon reste un choix (« Écran coupé »).
`SleepPolicy` en décide à partir des heures fixes et du temps écoulé depuis le dernier contact.

**Des mises à jour sans serveur à tenir.** GitHub compilait déjà chaque changement : pour `main`, il en fait aussi une version
publiée. `tools/publier.mjs` y joint `version.json` : son numéro, sa taille, et les titres des commits, que le cadre affiche. Le
numéro est l'heure du dernier commit : personne n'a à le changer, et comparer deux nombres suffit à savoir si une version est
plus récente. Le cadre lit une adresse fixe (`releases/latest/download/version.json`), pas l'API de GitHub, dont le nombre de
demandes est limité.

**S'installer sans demander, sans root.** Android 8.1 demande un accord à chaque installation, sauf à l'appli « propriétaire de
l'appareil ». `automatiser` donne ce rôle à l'appli, qui ne se sert d'aucun de ses autres pouvoirs. Elle seule peut le rendre
sans réinitialiser le cadre : `restaurer` le lui demande, par un message que seul ADB peut envoyer (`DisownReceiver`).
`Updater` attend que personne ne regarde (`SleepPolicy.canRestart`), et n'essaie seul chaque version qu'une fois : refusée, elle
attend un appui sur « Installer » au lieu d'être téléchargée sans fin.

**Des autorités de certification livrées avec l'appli.** Un Android de 2017 ne connaît pas les autorités créées depuis, dont
GitHub peut se mettre à dépendre du jour au lendemain. Le cadre ne pourrait alors plus se mettre à jour pour s'en remettre.
`res/raw/autorites.pem` en ajoute quinze, prises dans la liste de Mozilla : Let's Encrypt, Sectigo, DigiCert, Google, GlobalSign,
Microsoft et Certainly. À partir d'Android 7, tous les échanges de l'appli en profitent.

**`targetSdk 28`.** À partir de 29, Android interdit de lire librement la carte SD. L'appli ne passe pas par le Play Store :
rien n'oblige à monter plus haut.

## Horloges en relief

`SolidView` donne à l'horloge son propre thread et sa propre surface : le reste de l'appli ne l'attend jamais.

- **Rien ne bouge, rien n'est dessiné.** À chaque minute, l'heure s'anime et la vue change un peu d'angle, puis tout
  s'arrête en moins de trois secondes. Le mouvement continu est un réglage, éteint au départ.
- **Une lumière et des reflets peints d'avance.** `Studio` éclaire toutes les pièces de la même façon, avec deux lectures de
  texture par pixel et le fond dessiné en dernier. Une image demande 12 à 55 appels de dessin selon le cadran.
- **Les ombres sont trichées** : un carré flou derrière une pièce, une bande sombre sous un volet qui tombe, un calcul par
  voisin pour les blocs. Aucune ne redessine la scène.
- **La finesse s'adapte.** `FrameGovernor` mesure les images par seconde. Si le cadre ne suit pas, l'image est calculée plus
  petite, jusqu'à la moitié, et l'écran l'agrandit sans rien coûter. « Infos » donne la mesure.
- **En cas d'échec**, l'horloge épurée prend la place, sans plantage.

## Mémoire

Mémoire totale de l'appli, mesurée sur un Android 8.1 émulé :

| Écran | Mesure | |
|---|---|---|
| Horloges à plat | 15 Mo | Dessinées au trait, aucune image. Redessinées une fois par minute. La météo suit le même principe |
| Horloges en relief | 12 à 18 Mo | Et environ 15 Mo pour la puce graphique, par le calcul : trois images de la taille de l'écran, et moins de 3 Mo de textures. Tout est rendu en quittant l'écran |
| Trains | 14 à 22 Mo | La réponse décrit toute la ligne : elle est lue puis oubliée, seuls les trains du trajet sont gardés |
| Trains, par le navigateur intégré | environ 130 Mo | Avant Android 10 seulement, donc sur ce cadre. Détruit dès qu'on quitte l'écran, mais l'appli garde ensuite une quarantaine de Mo de plus |
| Photos | 24 Mo | Deux images à la taille de l'écran, réutilisées sans fin. La photo d'origine n'est jamais chargée entière |
| Flux distant | 22 Mo | Trois tampons compressés et une image, réutilisés. Une image en retard est sautée |
| Page web | environ 150 Mo | Navigateur compris. Détruite dès qu'on quitte l'écran, mais l'appli garde ensuite une trentaine de Mo de plus. Si Android tue la page faute de mémoire, l'appli survit et le dit |

## Robustesse

- **Plantage** : l'erreur est notée, visible dans « Infos », et l'appli redémarre aussitôt.
- **Plantages répétés** : après 4 démarrages en 3 minutes, `StartGuard` passe en mode sans échec. Seule une horloge
  s'affiche, le menu et la télécommande restent accessibles pour retirer l'écran fautif.
- **Nouvelle version qui plante** : le mode sans échec continue à chercher des mises à jour, et la suivante remet le cadre en
  route. Les plantages d'avant une mise à jour ne comptent plus contre elle.
- **Mise à jour interrompue** : Android ne remplace l'appli que si l'APK est entier et signé avec la même clé.
- **Mise à jour réussie** : pour remplacer l'appli, Android la ferme, et peut ressortir l'écran d'accueil d'avant, celui de
  Frameo. La nouvelle version repasse devant dès qu'elle est en place (`ReplacedReceiver`).
- **Puce graphique qui refuse la 3D** : l'horloge épurée remplace l'horloge en relief.
- **Photo illisible ou coupée** pendant la copie : sautée.
- **Coupure de courant** : les réglages sont écrits à côté puis renommés. Un fichier abîmé est mis de côté.
- **Heure** : le cadre n'a pas de pile. Quand il récupère l'heure sur Internet, tout est recalculé.
- **Réseau** : la météo, les trains, les pages et les flux réessaient tout seuls, de plus en plus rarement. Un horaire de
  train qui date reste affiché, avec l'heure à laquelle il a été reçu.

## Télécommande

`HttpServer` est un petit serveur maison : 4 threads, requêtes bornées en taille et en temps. L'API demande un code à 6
chiffres tiré au hasard à la première utilisation, et ralentit après plusieurs essais ratés.

| Route | |
|---|---|
| `GET /api/state` | Ce qui est affiché, photos trouvées, mises à jour, mémoire, fluidité des horloges 3D, dernière erreur |
| `GET /api/schema` | Description de tous les réglages et types d'écran |
| `GET /api/config`, `PATCH /api/config` | Lire et modifier, partiellement |
| `POST /api/action` | `next`, `previous`, `pause`, `resume`, `wake`, `leaveSafeMode`, `searchUpdate`, `installUpdate` |
| `GET /api/preview.jpg` | Capture de ce que montre le cadre |
| `GET /api/folders`, `GET /api/places?q=` | Dossiers de la carte, recherche de ville |

Exemple, depuis un PC du réseau :

```bash
curl -X PATCH -H "X-Pin: 123456" -d '{"display":{"brightness":40}}' http://192.168.1.50:8080/api/config
```

Dans `screens`, l'ordre de la liste est celui du défilement, et un écran absent est supprimé. Il suffit de donner `id`,
`type` et les réglages à changer : les autres sont gardés.

La liaison n'est pas chiffrée : elle est prévue pour ton réseau local. N'ouvre pas ce port sur Internet.

## Clé de signature

Les APK sont signés avec `app/cle-dev.keystore`, une clé **publique** : celui de GitHub et ceux que tu compiles sont
interchangeables, et le plus récent remplace l'autre. En contrepartie, elle ne prouve pas d'où vient une mise à jour. Ce qui
protège le cadre, c'est qu'il ne les prend qu'à l'adresse de ce dépôt (`Releases.SITE`), par une liaison chiffrée.

Pour utiliser ta propre clé, à la racine du dépôt :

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
il faut donc désinstaller l'ancienne une fois, et ses réglages sont perdus. Pour la même raison, les versions publiées par
GitHub ne peuvent plus s'installer sur ce cadre : choisis « Ne pas chercher » dans Réglages → Mises à jour.
