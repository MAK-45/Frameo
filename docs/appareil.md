# Le cadre : ce qu'on sait, ce qui reste à vérifier

**Verdict : le projet est possible, sans root.** Frameo prévoit officiellement un accès ADB sur ses cadres, et une appli
ordinaire peut devenir l'écran d'accueil d'Android.

Rien ici n'a encore été mesuré sur l'appareil réel. La commande `node tools/cadre.mjs identifier` lèvera les doutes en
quelques secondes : corrige alors ce fichier.

En attendant, l'appli a été essayée sur un Android 8.1 émulé, avec le même écran : photos de la carte SD, retrait de la
carte, extinction et rallumage de la nuit, redémarrage, menu tactile, horloges 3D, télécommande, flux distant, page web,
remplacement d'une fausse appli Frameo puis retour en arrière.

Ce qui n'a encore jamais été vu en vrai (à rayer au fur et à mesure) :

- Sur le cadre : la fluidité, l'extinction de l'écran, le Wi-Fi, et le menu exact de l'accès ADB.
- Les horloges 3D sur une vraie puce graphique. Une fois qu'une d'elles a bougé, Réglages → Infos donne ses images par
  seconde et sa finesse : autour de 30 ou plus, et 100 %, tout va bien.
- Les prévisions d'Open-Meteo lues en direct. La recherche de ville a marché, mais le service refusait les prévisions à
  l'adresse partagée du cloud (quota du jour dépassé). Leur lecture est testée sur une réponse d'exemple.
- La télécommande sur un vrai téléphone : elle n'a été essayée que sur des téléphones simulés.
- Les trains demandés par le cadre lui-même : l'appli n'a été essayée qu'avec une vraie réponse enregistrée. Depuis le cloud,
  le pare-feu d'Île-de-France Mobilités laisse passer `curl`, mais prend pour un robot une demande qui se présente comme un
  appareil Android. On ne sait pas encore s'il fait pareil chez toi. Si c'est le cas, l'écran le dit : « prend le cadre pour
  un robot ».

## Confirmé par l'étiquette et la boîte

| | |
|---|---|
| Modèle | GBZK-1000Y, 10,1 pouces, tactile |
| Alimentation | 5 V, 2 A |
| Wi-Fi | 2,4 GHz seulement |
| Sous le pied | RESET, USB, carte micro-SD (marquée « TFCRAD »), alimentation |
| Appli d'origine | Frameo, manuel V1.01 |

## Très probable

Un cadre presque identique, l'AMABOO GBZK-Y1000 du même fabricant (Shenzhen GBZK), a été examiné par d'autres
utilisateurs. Le tien a sans doute le même intérieur :

| | |
|---|---|
| Android | 8.1 (API 27). Ta supposition, « un 8 », est donc la bonne |
| Processeur | Rockchip RK3326, 4 cœurs Cortex-A35 à 1,5 GHz |
| Puce graphique | Mali-G31, intégrée à ce processeur |
| Mémoire | 1 Go, dont environ un tiers libre une fois Android démarré |
| Écran | 1280 × 800 |
| Navigateur intégré | WebView 106 : assez récent pour des pages modernes, mais lourd pour cette mémoire |
| Stockage | 32 Go internes, micro-SD jusqu'à 32 Go |

D'autres cadres vendus sous la marque Frameo tournent sous Android 6, 10 ou 11. L'appli accepte Android 6 et plus.

## Ce que ça impose

- **Mémoire** : une seule chose affichée à la fois, tout le reste est libéré. Le navigateur intégré coûte plus de 100 Mo,
  les horloges et la météo sont donc dessinées directement.
- **Puce graphique** : modeste. Les horloges 3D lui parlent sans navigateur, et seulement quand quelque chose bouge. Si elle
  ne suit pas, l'image perd un peu de finesse plutôt que de saccader. Une page three.js, elle, serait trop lourde : c'est
  le rôle, facultatif, du [rendu distant](rendu-distant.md).
- **Photos** : le format HEIC des iPhone n'est lu qu'à partir d'Android 9. Sur ce cadre, il faut du JPEG.
- **Pas de bouton « Accueil »** : l'appli ajoute un bouton « Retour au cadre » par-dessus les réglages d'Android.

## Limites et risques connus

| Risque | Ce qui est prévu |
|---|---|
| Certains cadres Android 11 refusent les applis inconnues | `installer` le détecte et l'explique. Peu probable sur Android 8.1 |
| Désactiver Frameo efface parfois le Wi-Fi qu'elle avait enregistré | `remplacer` prévient, vérifie, et ouvre les réglages Wi-Fi |
| Débrancher dans les 10 s annule la désactivation | `remplacer` attend 15 s et contrôle le résultat |
| Une mise à jour de Frameo pourrait reprendre l'écran d'accueil | `remplacer` la désactive, elle ne se met alors plus à jour |
| Frameo n'assure pas d'aide pour l'accès ADB | Rien n'est modifié dans le système. Le bouton RESET remet tout à neuf |
| Android 6 : la météo et les trains peuvent échouer, ses certificats sont trop anciens | Le reste fonctionne |

## Sources

- Accès ADB officiel : [How to Enable ADB on Your Frame](https://support.frameo.com/hc/en-us/articles/6126183308434--How-to-Enable-ADB-on-Your-Frame)
  et [How to Join the Beta Program](https://support.frameo.com/hc/en-us/articles/360021700959--How-to-Join-the-Beta-Program), Frameo
- Cadre jumeau AMABOO, RK3326 et Android 8.1 : [discussion](https://github.com/wesbos/photo-frame-dashboard/pull/136)
  et [liste d'appareils](https://github.com/wesbos/photo-frame-dashboard/blob/main/docs/devices.md)
- Caractéristiques commerciales : [test du cadre Luakug](https://cadrephotonumeriquewifi.com/p/luakug-cadre-photo-numerique-wi-fi-connecte/)
- Autres cadres Frameo transformés : [Immich Kiosk](https://docs.immichkiosk.app/misc/frameo/),
  [Home Assistant](https://community.home-assistant.io/t/frameo-as-hass-wall-mounted-dashboard/1026111)
- Wi-Fi perdu en désactivant Frameo : [Immich, discussion 31120](https://github.com/immich-app/immich/discussions/31120)
- Refus d'installation sous Android 11 : [ImmichFrame, discussion 406](https://github.com/immichFrame/ImmichFrame/discussions/406)
- Délai d'écriture de 10 s : [code d'Android](https://gitlab.e.foundation/e/os/android_frameworks_base/-/commit/1b7a2f88160445915b7e8e6f913b5723222751ac)
