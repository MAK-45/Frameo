# Cadre

Une appli libre pour cadre photo **Frameo** : tes photos lues sur la carte SD, des horloges, la météo, des pages web et
des animations three.js. Réglable du bout du doigt ou depuis ton téléphone. **Sans root, sans compte, sans serveur
extérieur** : tout reste chez toi.

![Quatre écrans du cadre : une photo avec l'heure, la météo, l'horloge à volets et l'horloge 3D](docs/images/apercu.jpg)

- **Photos** de la carte SD : dossiers, ordre aléatoire, rotation automatique, fondu, fond flou au lieu de bandes noires.
- **Horloges** dessinées par le cadre : épurée, à aiguilles, à volets, en toutes lettres.
- **Météo** sur 6 jours, sans clé ni compte.
- **Pages web** légères, affichées par le cadre.
- **Flux distant** : une page three.js tourne sur un PC, le cadre ne fait qu'afficher les images.
- **Télécommande** : un QR code sur le cadre, et ton téléphone règle tout avec un aperçu en direct.
- **Mode nuit** : écran éteint ou horloge discrète, aux heures de ton choix.

## Par où commencer

1. [Est-ce que mon cadre convient ?](docs/appareil.md) En bref : Android 6 ou plus, et l'accès ADB de Frameo.
2. [Installer pas à pas](docs/installation.md), avec le retour en arrière.
3. [Afficher du three.js depuis un PC](docs/rendu-distant.md).

En résumé, une fois l'accès ADB activé sur le cadre :

```bash
node tools/cadre.mjs identifier   # le cadre convient-il ?
node tools/cadre.mjs installer    # l'appli devient l'écran d'accueil, Frameo reste en place
node tools/cadre.mjs remplacer    # plus tard, quand tout te convient
node tools/cadre.mjs restaurer    # tout remettre comme avant
```

## Développer

```bash
./gradlew check assembleRelease   # tests et APK (JDK 17+ et SDK Android)
./gradlew :core:devServer         # la télécommande dans un navigateur, avec un faux cadre
npm ci --prefix renderer && npm test --prefix renderer
node --test tools/cadre.test.mjs
```

[Architecture et choix techniques](docs/architecture.md). Le projet est configuré pour Claude Code : `CLAUDE.md` donne le
contexte, et des skills guident les tâches courantes : `nouvel-ecran`, `nouvelle-horloge`, `nouvelle-scene-3d`,
`essayer-sur-android`, `installer-cadre`.

## Idées pour la suite

- Envoyer des photos du téléphone vers le cadre
- Lire des vidéos
- Flux distant en H.264, plus fluide et plus léger pour le Wi-Fi
- Agenda, listes, domotique, messages de la famille
