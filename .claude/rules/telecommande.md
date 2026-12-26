---
paths:
  - "app/src/main/assets/remote/**"
  - "core/src/main/kotlin/**/remote/**"
---

# Télécommande (page du téléphone et son serveur)

- Page servie par le cadre, qui doit marcher sans Internet : aucune bibliothèque, police ou image extérieure.
- Les formulaires viennent de `/api/schema`. Si un réglage manque sur la page, c'est son `Field` qu'il faut corriger.
- Tout texte affiché passe par `h()` : jamais `innerHTML`, un nom d'écran ne doit rien pouvoir injecter.
- Toute route `/api/` exige le code (en-tête `X-Pin`). Les fichiers de la page, eux, sont publics.
- Mise au point : `./gradlew :core:devServer`, puis ouvre l'adresse affichée. Vérifie en largeur de téléphone, en thème
  clair et sombre.
