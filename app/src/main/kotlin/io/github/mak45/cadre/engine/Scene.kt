package io.github.mak45.cadre.engine

import android.content.Context
import android.view.SurfaceView
import android.view.View
import io.github.mak45.cadre.CadreApp
import io.github.mak45.cadre.config.Field
import io.github.mak45.cadre.config.Screen
import io.github.mak45.cadre.config.ScreenKind

/**
 * Ce qui est affiché en ce moment. Une seule scène existe à la fois : elle est créée quand son écran arrive et
 * détruite dès qu'il part. C'est ce qui garde la mémoire basse, quel que soit le nombre d'écrans configurés.
 */
abstract class Scene(protected val context: Context, protected val app: CadreApp, protected val screen: Screen) {
    abstract val view: View

    /** Afficher l'heure et la météo par-dessus. */
    open val showsOverlay: Boolean get() = false

    /** Laisser la scène recevoir les touches. Le menu s'ouvre alors en glissant depuis un bord. */
    open val interactive: Boolean get() = false

    /** Surface vidéo de la scène, s'il y en a une : elle demande une capture d'écran à part. */
    open val surface: SurfaceView? get() = null

    /** La vue vient d'être ajoutée à l'écran. */
    open fun start() {}

    /** La scène ne sera plus jamais affichée : tout doit être arrêté et libéré ici. */
    open fun stop() {}

    /** Avance ou recule à l'intérieur de la scène. Renvoie faux si elle n'a rien à faire défiler. */
    open fun step(direction: Int): Boolean = false

    open fun setPaused(paused: Boolean) {}
}

/** Un type d'écran complet : ses réglages, ce qu'il lui faut, et comment le créer. */
class ScreenType(
    id: String,
    label: String,
    about: String,
    fields: List<Field>,
    icon: String,
    plays: Boolean = false,
    /** Ce qui manque pour l'afficher, en une phrase, ou null si tout est prêt. */
    val missing: (CadreApp, Screen) -> String? = { _, _ -> null },
    val create: (Context, CadreApp, Screen) -> Scene,
) : ScreenKind(id, label, about, fields, icon, plays)

val Screen.type: ScreenType get() = kind as ScreenType
