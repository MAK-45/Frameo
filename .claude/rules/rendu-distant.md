---
paths:
  - "renderer/**"
---

# Rendu distant

- Le serveur n'ouvre que les pages de `scenes.json`, jamais une adresse reçue d'un client.
- Une page ne tourne que si quelqu'un la regarde, et 30 s de plus.
- Un client lent saute des images : rien ne doit s'accumuler (`Stream`).
- Cible : 1280 × 800, 15 images par seconde. Le processeur du cadre décode du JPEG, il ne suit pas au-delà.
- Une scène doit rester jolie sans carte graphique : teste avec `?heure=10:08` et regarde l'image de
  `/image/<scène>.jpg`.
