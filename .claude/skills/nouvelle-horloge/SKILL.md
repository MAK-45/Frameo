---
name: nouvelle-horloge
description: Ajoute un cadran d'horloge dessiné par le cadre lui-même. À utiliser quand on demande une nouvelle horloge ou un nouveau style d'heure, sauf s'il s'agit de 3D ou de three.js.
---

# Ajouter un cadran

1. **Crée `app/src/main/kotlin/io/github/mak45/cadre/clock/<Nom>Face.kt`** : une classe qui hérite de `ClockFace` et ne
   fait que dessiner. `MinimalFace` est l'exemple le plus court, `FlipFace` montre une animation.
   - Toutes les tailles se calculent à partir de `width` et `height`.
   - Les `Paint`, `Path` et `RectF` sont créés à la construction, jamais dans `draw`.
   - `look` donne la couleur choisie et dit s'il faut les secondes et la date : respecte les trois.
   - Pour une animation, `animating` renvoie vrai tant que la position finale n'a pas été dessinée. Moins d'une seconde.

2. **Ajoute une ligne à `CLOCK_FACES`** dans `clock/ClockFace.kt`. L'identifiant est enregistré dans les réglages : ne le
   change plus ensuite.

3. **Vérifie** : `./gradlew :app:testDebugUnitTest`, puis regarde les captures `horloge-<id>-*.png` dans
   `app/build/captures/`. Contrôle 10:08, 23:59 et 01:11, en paysage et en portrait, lisibles depuis trois mètres.
