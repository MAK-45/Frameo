---
name: installer-cadre
description: Compile l'appli et l'installe sur le cadre branché en USB.
argument-hint: "[installer | automatiser | remplacer | restaurer]"
disable-model-invocation: true
---

# Installer sur le vrai cadre

Demande : $ARGUMENTS (vide = installer)

1. `node tools/cadre.mjs identifier`. Si le cadre n'est pas détecté, donne l'explication affichée et arrête-toi.
   Si les informations contredisent `docs/appareil.md`, corrige ce fichier : c'est la première mesure sur l'appareil réel.
2. `./gradlew check assembleRelease`. N'installe rien si un test échoue.
3. `node tools/cadre.mjs installer`.
4. `node tools/cadre.mjs capture` et regarde l'image. Puis `node tools/cadre.mjs memoire`, à comparer avec
   `docs/appareil.md`.
5. Fais afficher une horloge 3D pendant deux changements de minute, puis lis « Horloges en relief » dans Réglages → Infos :
   images par seconde et finesse. Personne ne les a encore mesurées sur un vrai cadre, note-les dans `docs/appareil.md`.
6. Dis que les versions suivantes arrivent par le Wi-Fi dès qu'elles sont sur `main`, et que `automatiser` évite d'avoir à les
   accepter une par une. Ne le lance que si c'est demandé.
7. `remplacer` et `restaurer` seulement si c'est demandé. Avant `remplacer`, rappelle que le Wi-Fi peut être à
   ressaisir. Après, attends la fin de la commande avant tout redémarrage.

Jamais de `adb root`, de `su`, de `remount` ni de mode fastboot, même si le cadre l'accepte.
