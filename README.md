# Cadre

Une appli libre pour cadre photo **Frameo** : tes photos lues sur la carte SD, des horloges en 3D, la météo, tes prochains
trains et des pages web. Réglable du bout du doigt ou depuis ton téléphone. **Le cadre et le téléphone, rien d'autre** : ni
root, ni compte, ni serveur, et l'ordinateur ne sert qu'à l'installation. Tout reste chez toi.

![Six écrans du cadre : horloges à volets, en blocs, à tubes Nixie et à aiguilles, une photo avec l'heure, la météo](docs/images/apercu.jpg)

- **Horloges** dessinées par le cadre lui-même : cinq en 3D (volets, rouleaux, aiguilles, mur de blocs, tubes Nixie) et
  six à plat, dont deux de Noël : une guirlande, et un lutin qui écrit l'heure dans la neige. Couleur, ambiance claire ou
  sombre, secondes et date au choix.
- **Photos** de la carte SD : dossiers, ordre aléatoire, rotation automatique, fondu, fond flou au lieu de bandes noires.
- **Météo** sur 6 jours, sans clé ni compte.
- **Trains** de la ligne J en temps réel : les minutes avant le prochain, « Direct » ou « Non direct », la voie et le retard.
  Ouvre-les au moment de partir : 20 minutes plus tard, l'écran s'éteint tout seul. C'est le seul écran qui demande une clé,
  gratuite : [comment l'obtenir](docs/installation.md#afficher-tes-prochains-trains).
- **Pages web** légères, affichées par le cadre.
- **Allumage** aux heures de ton choix, avec d'autres heures le week-end, ou tant que quelqu'un y touche. Un doigt rallume
  l'écran.
- **Flux distant**, facultatif : les images d'une caméra, ou d'une page trop lourde pour le cadre, calculée par un PC.
- **Mises à jour** : le cadre trouve lui-même les nouvelles versions publiées ici. Il les installe d'un appui, ou
  [tout seul](docs/installation.md#mettre-à-jour).

Touche l'écran : un menu s'ouvre par-dessus ce qui est affiché, pour passer d'un mode à l'autre. Le téléphone propose la
même chose, avec un aperçu en direct et tous les réglages. Il suffit de scanner le QR code du cadre, sans rien installer.

![Le menu du cadre par-dessus une horloge 3D, et la même horloge réglée depuis un téléphone](docs/images/menu.jpg)

![L'écran Trains : le prochain part dans 4 minutes et n'est pas direct, le suivant l'est ; à droite, la page du téléphone](docs/images/trains.jpg)

## Par où commencer

1. [Est-ce que mon cadre convient ?](docs/appareil.md) En bref : Android 6 ou plus, et l'accès ADB de Frameo.
2. [Installer pas à pas](docs/installation.md), avec le retour en arrière.
3. Facultatif : [afficher une page three.js calculée par un PC](docs/rendu-distant.md).

En résumé, une fois l'accès ADB activé sur le cadre :

```bash
node tools/cadre.mjs identifier   # le cadre convient-il ?
node tools/cadre.mjs installer    # l'appli devient l'écran d'accueil, Frameo reste en place
node tools/cadre.mjs automatiser  # facultatif : les nouvelles versions s'installent toutes seules
node tools/cadre.mjs remplacer    # plus tard, quand tout te convient
node tools/cadre.mjs restaurer    # tout remettre comme avant
```

## Développer

```bash
./gradlew check assembleRelease   # tests et APK (JDK 17+ et SDK Android)
./gradlew :core:devServer         # la télécommande dans un navigateur, avec un faux cadre
npm ci --prefix renderer && npm test --prefix renderer
node --test tools/*.test.mjs
```

[Architecture et choix techniques](docs/architecture.md). Le projet est configuré pour Claude Code : `CLAUDE.md` donne le
contexte, et des skills guident les tâches courantes : `nouvelle-horloge` (à plat ou en 3D), `nouvel-ecran`,
`essayer-sur-android`, `installer-cadre`, et `nouvelle-scene-3d` pour le rendu sur PC.

## Idées pour la suite

- Envoyer des photos du téléphone vers le cadre
- Lire des vidéos
- Flux distant en H.264, plus fluide et plus léger pour le Wi-Fi
- Agenda, listes, domotique, messages de la famille
