---
paths:
  - "app/src/main/kotlin/**"
---

# Appli Android

- Le thread principal ne fait ni réseau ni lecture de carte SD : `app.disk` pour les photos, `app.network` pour le reste.
  Reviens avec `app.main.post { … }`, en vérifiant que la scène n'a pas été arrêtée entre-temps.
- Un `Runnable` programmé, un écouteur ajouté, un `Bitmap` créé dans `start()` : son contraire est dans `stop()`.
- Un minuteur vise la prochaine échéance utile, pile à la minute ou à la seconde. Pas de boucle à 60 images par seconde,
  sauf pendant une animation brève (`ClockFace.animating`).
- Les images sont décodées à la taille de l'écran et réutilisées (`PhotoDecoder`, `inBitmap`), jamais chargées entières.
- `WebView` coûte plus de 100 Mo : une seule à la fois, détruite dès qu'on quitte l'écran.
- `Stage.refresh()` recalcule tout et n'agit que si le résultat change : appelle-la plutôt que de modifier l'affichage
  directement.
- Les menus se construisent avec `Ui` et `FieldForm`. Une cible tactile mesure au moins 48 dp.
