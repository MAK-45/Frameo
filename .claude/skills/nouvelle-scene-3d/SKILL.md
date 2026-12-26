---
name: nouvelle-scene-3d
description: Crée une scène three.js ou une animation lourde calculée sur le PC et diffusée au cadre en images. À utiliser pour toute demande de 3D, de WebGL, de shaders ou d'animation trop lourde pour le cadre.
---

# Ajouter une scène au rendu distant

1. **Copie `renderer/scenes/horloge-3d/`** sous un nouveau nom (a-z, 0-9 et tirets). `index.html` déclare déjà three.js.

2. **Écris la scène.**
   - Anime avec `renderer.setAnimationLoop`. Le serveur limite déjà la cadence à celle du cadre.
   - Calcule les mouvements à partir du temps écoulé, jamais du nombre d'images.
   - Beaucoup d'objets semblables : un seul `InstancedMesh`.
   - L'image est envoyée en JPEG : évite le grain, les trames fines et les dégradés presque noirs.
   - Accepte `?heure=HH:MM` pour figer l'heure, et gère le portrait.

3. **Déclare-la dans `renderer/scenes.json`** : `"ma-scene": { "url": "/scenes/ma-scene/" }`. On peut ajouter `width`,
   `height`, `fps` et `quality`. Une page extérieure s'ajoute de la même façon, avec son adresse complète.

4. **Vérifie** : `npm test --prefix renderer`, puis `npm start --prefix renderer` et regarde
   `http://localhost:8090/image/ma-scene.jpg`. Sur une machine sans carte graphique, mesure la cadence du flux.

5. **Donne l'adresse à saisir dans le cadre** : `http://<adresse du PC>:8090/flux/ma-scene`, écran « Flux distant ».
