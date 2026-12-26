---
paths:
  - "app/src/main/assets/remote/**"
  - "core/src/main/kotlin/**/remote/**"
---

# Télécommande (page du téléphone et son serveur)

- Page servie par le cadre, qui doit marcher sans Internet : aucune bibliothèque, police ou image extérieure.
- Les formulaires viennent de `/api/schema`. Si un réglage manque sur la page, c'est son `Field` qu'il faut corriger. Les
  galeries, les pastilles, les pictogrammes et les conditions (`onlyIf`) en viennent aussi.
- N'envoie que ce qui change : dans `screens`, un écran sans ses réglages les garde. Deux changements rapprochés ne
  s'effacent donc pas l'un l'autre.
- La page se redessine à chaque changement : un élément qu'on peut toucher garde le même `id`, pour ne pas perdre le focus.
- Tout texte affiché passe par `h()` : jamais `innerHTML`, un nom d'écran ne doit rien pouvoir injecter.
- Toute route `/api/` exige le code (en-tête `X-Pin`). Les fichiers de la page, eux, sont publics.
- Mise au point : `./gradlew :core:devServer`, puis ouvre l'adresse affichée. Vérifie en largeur de téléphone, en thème
  clair et sombre.
