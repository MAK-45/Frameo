---
paths:
  - "core/**"
---

# Cœur (sans Android)

- Aucun `import android.*`. `org.json` est la seule exception : Android le fournit, le PC utilise une copie identique.
- Toute logique qui peut vivre ici doit y être plutôt que dans `app/` : c'est ce qui la rend testable en une seconde.
- L'heure et le hasard sont passés en paramètre, jamais lus dans la fonction : les tests restent reproductibles.
- Ce qui vient du réseau ou du disque est hostile ou abîmé : tailles bornées, valeurs validées, pas d'erreur qui
  remonte jusqu'à l'affichage.
- Chaque comportement a son test, nommé par une phrase en français : `` `une adresse refusee ne fait pas perdre l'ancienne` ``.
