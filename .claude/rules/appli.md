---
paths:
  - "app/src/main/kotlin/**"
---

# Appli Android

- Le thread principal ne fait ni réseau ni lecture de carte SD : `app.disk` pour les photos, `app.network` pour le reste.
  Reviens avec `app.main.post { … }`, en vérifiant que la scène n'a pas été arrêtée entre-temps.
- Un `Runnable` programmé, un écouteur ajouté, un `Bitmap` créé dans `start()` : son contraire est dans `stop()`.
- Un minuteur vise la prochaine échéance utile, pile à la minute ou à la seconde. Pas de boucle à 60 images par seconde,
  sauf pendant une animation brève ou douce (`ClockFace.motion`), que l'on peut éteindre.
- Les images sont décodées à la taille de l'écran et réutilisées (`PhotoDecoder`, `inBitmap`), jamais chargées entières.
- `WebView` coûte plus de 100 Mo : une seule à la fois, détruite dès qu'on quitte l'écran.
- `Stage.refresh()` recalcule tout et n'agit que si le résultat change : appelle-la plutôt que de modifier l'affichage
  directement.
- Les menus se construisent avec `Ui`, `Pieces` et `FieldForm`. Une cible tactile mesure au moins 48 dp. Le menu principal
  (`Panels`) liste de lui-même les écrans et les types d'écran : n'y ajoute rien à la main.

## Horloges en relief (`gl/`, `clock/*Face.kt`)

- Tout se passe sur le thread de `SolidView`, y compris la création des formes et des textures. Rien à libérer à la main : la
  mémoire graphique est rendue d'un bloc quand la surface disparaît.
- `animate` et `draw` sont appelées à chaque image et ne créent aucun objet : pas de `List` parcourue ni créée, pas de texte
  assemblé, pas de lambda qui retient une variable. Un `Array` ou un `FloatArray` se parcourt sans rien créer.
- `animate` dit ce qui bouge encore. `FAST` seulement pour un mouvement bref, `SLOW` pour le reste (30 images par seconde),
  `NONE` dès que c'est possible : le thread s'endort alors jusqu'au prochain changement d'heure.
- Un ressort (`Spring`) travaille autour de zéro. Loin de zéro, un `Float` n'avance plus assez finement : il n'arrive jamais,
  et l'horloge dessine sans fin.
- Dans un programme de pixels, les nombres ont une dizaine de bits de précision : reste près de 1, ou demande `FINE`.
- Une forme se fabrique dans `core/shape/`, où un test vérifie que chaque triangle est tourné du bon côté.
