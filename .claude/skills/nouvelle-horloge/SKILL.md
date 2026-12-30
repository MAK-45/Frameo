---
name: nouvelle-horloge
description: Ajoute un cadran d'horloge, à plat ou en 3D, dessiné par le cadre lui-même. À utiliser dès qu'on demande une nouvelle horloge, un nouveau style d'heure ou une horloge 3D, même si la demande parle de three.js.
---

# Ajouter un cadran

Le cadre dessine toutes ses horloges sans page web ni PC. Un cadran three.js ne se reprend pas tel quel : on refait la même
idée avec les outils ci-dessous, environ dix fois moins gourmands sur cet appareil.

## À plat

Crée `app/src/main/kotlin/io/github/mak45/cadre/clock/<Nom>Face.kt` : une classe qui hérite de `ClockFace` et ne fait que
dessiner. `MinimalFace` est l'exemple le plus court, `FlipFace` montre une animation.

- Toutes les tailles se calculent à partir de `width` et `height`.
- Les `Paint`, `Path` et `RectF` sont créés à la construction, jamais dans `draw`.
- `look` donne la couleur choisie et dit s'il faut les secondes et la date : respecte les trois.
- Pour une animation, `motion` dit ce qui bouge encore après `draw` : `FAST` pour un mouvement bref, `SLOW` (une image sur deux)
  pour un mouvement continu, `NONE` dès que la position finale est dessinée. Un mouvement continu suit `look.lively`, pour
  qu'on puisse l'éteindre : ajoute `isLively = true` à sa ligne de `CLOCK_FACES`.
- Un décor qui remplit l'écran se peint une fois dans une image, dans `prepare`, et se rend dans `release`. Avec
  `hasScenery`, cela se passe sur un thread à part. `GarlandFace` et `FootprintsFace` le montrent. Leurs chiffres d'un seul trait (`Stroke`) servent à tout ce qui s'écrit : fil, pas, craie…

## En relief

Même dossier, une classe qui hérite de `SolidFace`. `DrumsFace` est l'exemple le plus court, `HandsFace` montre les ombres,
`NixieFace` la transparence et la lumière, `BlocksFace` beaucoup d'objets semblables.

1. **`create()`** fabrique les formes avec `ShapeBuilder` : `cut` découpe une pièce plate aux arêtes adoucies, `turn` tourne
   une pièce ronde, `placed` déplace, `repeat` répète. Les textes et motifs sont peints dans une `Texture` avec un `Canvas`.
2. **`resize()`** appelle `frame(largeur, hauteur, …)` avec la taille à montrer, en paysage puis en portrait.
3. **`show()`** donne les nouvelles cibles aux ressorts (`Spring`, `Wheel`) ; **`animate()`** les fait avancer et dit ce qui
   bouge encore.
4. **`draw()`** suit toujours cet ordre : `studio.begin()`, les pièces de l'avant vers l'arrière, `studio.wall()`, puis les
   ombres, les textes et les lueurs, et `caption()` pour la date.

Repères : 12 à 55 appels de dessin, 3 000 à 35 000 triangles, textures de 1 à 3 Mo. Les règles à ne pas enfreindre, dont
« aucun objet créé par image », sont dans `.claude/rules/appli.md`.

## Dans les deux cas

1. **Ajoute une ligne à `CLOCK_FACES`** dans `clock/ClockFace.kt`. L'identifiant est enregistré dans les réglages : ne le
   change plus ensuite. `hasSeconds`, `hasMoods`, `isSolid` et `isLively` disent quels réglages lui montrer.

2. **Fais sa vignette**, `app/src/main/assets/remote/cadran-<id>.jpg` : elle sert au menu et au téléphone, et un test la
   réclame. Affiche le cadran sur l'émulateur (skill `essayer-sur-android`) ou sur le cadre, puis enregistre son aperçu :

   ```bash
   curl -X PATCH -H "X-Pin: <code>" http://127.0.0.1:18081/api/config \
     -d '{"pinned":"clock-1","screens":[{"id":"clock-1","type":"clock","face":"<id>","accent":"amber","date":false}]}'
   sleep 5
   curl -H "X-Pin: <code>" http://127.0.0.1:18081/api/preview.jpg -o app/src/main/assets/remote/cadran-<id>.jpg
   ```

   Attention, la première commande remplace la liste des écrans : à réserver à l'émulateur.

3. **Vérifie.** `./gradlew check`, puis regarde le résultat, en paysage et en portrait. Il doit être lisible depuis trois
   mètres.
   - À plat : les captures `horloge-<id>-*.png` dans `app/build/captures/`, à 10:08, 23:59 et 01:11.
   - En relief : sur l'émulateur, pendant un changement de minute, en ambiance claire et sombre. `SolidFaceTest` a déjà
     vérifié, sans rien afficher, que le cadran ne plante pas et finit par s'arrêter de bouger.

4. **Sur le vrai cadre**, Réglages → Infos donne les images par seconde et la finesse des horloges en relief.
