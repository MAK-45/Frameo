---
name: nouvel-ecran
description: Ajoute un type d'écran au cadre (agenda, citation, domotique, compte à rebours, bourse…). À utiliser dès qu'on demande d'afficher un nouveau genre de contenu sur le cadre.
---

# Ajouter un type d'écran

1. **Choisis la forme la plus légère.**
   - Du texte ou un dessin simple : une vue Android, comme `WeatherScene`. C'est le cas normal.
   - De la 3D : la puce graphique du cadre, sur une surface à part, comme `SolidView` et `gl/`.
   - Une page web existante et légère : l'écran « Page web » suffit, sans code.
   - Une page three.js lourde : le rendu distant (skill `nouvelle-scene-3d`), seulement si un PC peut rester allumé.

2. **Sépare la logique de l'affichage.** Ce qui calcule, lit du JSON ou choisit va dans `core/`, avec ses tests d'abord.
   Si les données viennent d'Internet, `TrainRepository` est le modèle : rien n'est demandé tant que l'écran n'est pas
   affiché, et `TrainsScreenTest` le vérifie avec un faux serveur. `httpGet` suffit, sauf pour un site qui n'accepte que TLS 1.3 :
   `Browser` prend alors le relais.

3. **Crée `app/src/main/kotlin/io/github/mak45/cadre/scenes/<Nom>Scene.kt`** sur ce modèle :

   ```kotlin
   val CountdownType = ScreenType(
       id = "countdown", // enregistré dans les réglages : ne change plus ensuite
       label = "Compte à rebours",
       about = "Les jours qui restent avant une date.",
       icon = "M5 4 L19 4 L12 12 Z M12 12 L19 20 L5 20 Z", // tracé SVG sur 24 × 24 : seulement M, L, C, A et Z
       fields = listOf(Text("title", "Titre", hint = "Vacances")),
       missing = { _, screen -> if (screen.values.text("title").isEmpty()) "Donne-lui un titre." else null },
       create = ::CountdownScene,
   )

   class CountdownScene(context: Context, app: CadreApp, screen: Screen) : Scene(context, app, screen) {
       override val view = CountdownView(context, screen.values.text("title"))
       override fun start() { /* minuteurs, écouteurs */ }
       override fun stop() { /* le contraire exact de start() */ }
   }
   ```

   `missing` renvoie une phrase qui dit quoi faire, ou `null` si tout est prêt. Un écran incomplet est sauté dans le
   défilement, et la phrase s'affiche sur le cadre et sur le téléphone.

   Quatre possibilités en plus :
   - `plays = true` si l'écran défile de lui-même, comme un diaporama : le menu lui donne alors Pause et Suivant.
   - Un `Choice` dont les `Option` ont une `image` (un fichier de `assets/remote/`) devient une galerie, proposée dans le menu
     du cadre. Glisser du doigt passe d'une option à l'autre.
   - `.onlyIf("autre", listOf("valeur"))` cache un réglage qui n'a de sens qu'avec certaines valeurs d'un autre, et
     `.onlyIf("interrupteur")` seulement quand celui-ci est allumé.
   - `fields = listOf(…) + Screen.PASSING` pour un écran qu'on regarde avant de partir, comme les trains : il reste un moment,
     puis l'écran devient noir, et un doigt ramène l'affichage habituel. Il ne défile pas de lui-même.

4. **Ajoute-le à `SCREEN_TYPES`** dans `engine/ScreenTypes.kt`. Le menu du cadre et la page du téléphone le proposent alors
   tout seuls.

5. **Vérifie** : ajoute l'écran à `ScreenshotTest`, lance `./gradlew check`, puis regarde l'image dans
   `app/build/captures/`, en paysage et en portrait.
