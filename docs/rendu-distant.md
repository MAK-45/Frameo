# Rendu distant : une page lourde calculée par un PC

**C'est facultatif.** Les horloges 3D n'en ont pas besoin : le cadre les dessine lui-même, elles sont dans le menu.

Le rendu distant sert à autre chose : une page three.js déjà écrite, un tableau de bord trop lourd, une animation que le
navigateur du cadre ne suivrait pas. Il demande un ordinateur allumé en permanence, qui calcule à la place du cadre :

```
PC, mini-PC ou serveur                               Cadre
┌──────────────────────────────┐   Wi-Fi    ┌──────────────────────┐
│ Chromium affiche la page     │  images    │ écran « Flux distant »│
│ (three.js, WebGL, CSS…)      │ ─────────► │ décode et affiche     │
└──────────────────────────────┘   JPEG     └──────────────────────┘
```

N'importe quelle page convient : une scène écrite ici, ou un site qui tourne déjà chez toi.

## Démarrer

Il faut Node.js 20 ou plus, et Chrome, Edge ou Chromium sur la machine.

```bash
cd renderer
npm install
npm start
```

Le serveur affiche les adresses à saisir. Sur le cadre ou sur le téléphone : Écrans → Ajouter → **Flux distant**, puis
colle l'adresse, par exemple `http://192.168.1.20:8090/flux/horloge-3d`. L'aperçu est sur <http://localhost:8090>.

La page ne tourne que lorsqu'un cadre la regarde. Le serveur peut donc rester lancé en permanence.

## Ajouter une page

Dans `renderer/scenes.json` :

```json
{
  "horloge-3d": { "url": "/scenes/horloge-3d/" },
  "domotique": { "url": "http://192.168.1.30:8123/tableau", "fps": 5 }
}
```

| Réglage | Par défaut | |
|---|---|---|
| `url` | | Page d'ici (`/scenes/…`) ou d'ailleurs (`http://…`) |
| `width`, `height` | 1280, 800 | Taille de l'image. Inverse-les si le cadre est debout |
| `fps` | 15 | Images par seconde au plus. Une page immobile n'en envoie presque pas |
| `quality` | 75 | Qualité JPEG |

Relance le serveur après une modification. Pour écrire ta propre scène, copie `renderer/scenes/horloge-3d/`, ou demande à
Claude Code : la marche à suivre est dans le skill `nouvelle-scene-3d`.

## Quelle machine ?

Avec une carte graphique, même intégrée, l'horloge 3D tient sans effort ses 15 images par seconde. **Sans carte
graphique**, le processeur fait tout. Mesures sur une machine de 4 cœurs :

| Taille de l'image | Horloge 3D | Débit |
|---|---|---|
| 1280 × 800 | 5 à 6 images/s | 4 Mbit/s |
| 800 × 500 | 9 images/s | 3,5 Mbit/s |

Dans ce cas, réduis `width` et `height` : le cadre agrandit l'image tout seul. Une page web simple, elle, tient 15 images
par seconde partout.

## Bon à savoir

- Le serveur n'ouvre que les pages de `scenes.json`, mais toute personne sur ton réseau peut voir le flux. N'y mets pas
  une page confidentielle, et n'ouvre pas ce port sur Internet.
- `NAVIGATEUR=/chemin/vers/chrome` impose un navigateur, `PORT=8091` change le port.
- L'écran « Flux distant » lit aussi directement la plupart des caméras IP en MJPEG.
