---
name: nouvel-ecran
description: Ajoute un type d'écran au cadre (agenda, citation, domotique, compte à rebours, bourse…). À utiliser dès qu'on demande d'afficher un nouveau genre de contenu sur le cadre.
---

# Ajouter un type d'écran

1. **Choisis la forme la plus légère.**
   - Du texte ou un dessin simple : une vue Android, comme `WeatherScene`. C'est le cas normal.
   - Une page web existante et légère : l'écran « Page web » suffit, sans code.
   - Une animation lourde ou du three.js : une scène dans `renderer/` (skill `nouvelle-scene-3d`), sans code dans l'appli.

2. **Sépare la logique de l'affichage.** Ce qui calcule, lit du JSON ou choisit va dans `core/`, avec ses tests d'abord.

3. **Crée `app/src/main/kotlin/io/github/mak45/cadre/scenes/<Nom>Scene.kt`** sur ce modèle :

   ```kotlin
   val CountdownType = ScreenType(
       id = "countdown", // enregistré dans les réglages : ne change plus ensuite
       label = "Compte à rebours",
       about = "Les jours qui restent avant une date.",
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

4. **Ajoute-le à `SCREEN_TYPES`** dans `engine/ScreenTypes.kt`. Les deux interfaces de réglage le proposent alors
   toutes seules.

5. **Vérifie** : ajoute l'écran à `ScreenshotTest`, lance `./gradlew check`, puis regarde l'image dans
   `app/build/captures/`, en paysage et en portrait.
