package io.github.mak45.cadre.clock

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import io.github.mak45.cadre.shape.Motion

/**
 * Ce que l'utilisateur a choisi pour son horloge. [bright] et [floating] ne concernent que les cadrans en relief, [lively]
 * que ceux qui ont une animation continue.
 */
class Look(
    val accent: Int, val seconds: Boolean, val date: Boolean, val bright: Boolean = false, val floating: Boolean = false,
    val lively: Boolean = false,
)

/** L'heure à dessiner. [date] est déjà en français, par exemple « Jeudi 25 décembre ». */
class ClockTime(val hour: Int, val minute: Int, val second: Int, val date: String) {
    /** Chiffre numéro [i] de l'heure écrite sur six chiffres : 0 pour les dizaines d'heures, 5 pour les secondes. */
    fun digit(i: Int): Int {
        val number = if (i < 2) hour else if (i < 4) minute else second
        return if (i % 2 == 0) number / 10 else number % 10
    }
}

/** Un cadran : dessiné à plat ([ClockFace]) ou en relief ([SolidFace]). */
sealed interface Dial

/**
 * Un cadran à plat. Il ne fait que dessiner : [ClockView] s'occupe du temps qui passe.
 *
 * Tout doit être calculé à partir de `width` et `height`, pour marcher en paysage comme en portrait.
 * Créer les [Paint] à la construction, jamais dans [draw]. Un décor qui remplit l'écran se peint dans [prepare] et se rend
 * dans [release].
 */
abstract class ClockFace(protected val look: Look) : Dial {
    abstract fun draw(canvas: Canvas, width: Float, height: Float, time: ClockTime)

    /** Ce qui bouge encore après [draw], donc quand redessiner. */
    open val motion: Motion get() = Motion.NONE

    /** Vrai si [prepare] prend du temps : [ClockView] l'appelle alors sur un thread à part, et ne dessine rien en attendant. */
    open val hasScenery: Boolean get() = false

    /** Peint le décor pour cette taille. Jamais en même temps que [draw]. */
    open fun prepare(width: Float, height: Float) = Unit

    /** Rend la mémoire du décor. */
    open fun release() = Unit

    protected fun text(family: String, color: Int, align: Paint.Align = Paint.Align.CENTER) =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = Typeface.create(family, Typeface.NORMAL)
            textAlign = align
            this.color = color
        }

    /** Plus grande taille de texte pour que [sample] tienne dans [maxWidth] × [maxHeight]. */
    protected fun Paint.fit(sample: String, maxWidth: Float, maxHeight: Float) {
        textSize = 100f
        textSize = minOf(maxWidth / measureText(sample), maxHeight / (-ascent() * CAP_HEIGHT)) * 100f
    }

    /** Écrit [text] centré verticalement sur [centerY], d'après la hauteur des chiffres et capitales. */
    protected fun Canvas.drawCentered(text: String, x: Float, centerY: Float, paint: Paint) =
        drawText(text, x, centerY - paint.ascent() * CAP_HEIGHT / 2, paint)

    protected companion object {
        const val INK = Color.WHITE
        val FAINT = Color.argb(140, 255, 255, 255)

        /** Hauteur des chiffres rapportée à la hauteur totale des lettres, pour la police Roboto. */
        const val CAP_HEIGHT = 0.77f

        fun two(value: Int): String = if (value < 10) "0$value" else value.toString()
    }
}

/**
 * Un cadran proposé dans les réglages. Sa vignette est `assets/remote/cadran-<id>.jpg`, pour le cadre et le téléphone.
 *
 * Les autres valeurs disent quels réglages lui montrer : [hasSeconds], [hasMoods] (sombre ou clair), [isSolid] (en relief)
 * et [isLively] (une animation continue, qu'on peut éteindre).
 */
class FaceChoice(
    val id: String, val label: String, val hasSeconds: Boolean = true, val hasMoods: Boolean = false, val isSolid: Boolean = false,
    val isLively: Boolean = false, val create: (Look) -> Dial,
) {
    val image = "cadran-$id.jpg"
}

/** Pour ajouter un cadran : une classe dans ce dossier, une ligne ici, et sa vignette. */
val CLOCK_FACES = listOf(
    FaceChoice("minimal", "Épurée", create = ::MinimalFace),
    FaceChoice("analog", "Aiguilles", create = ::AnalogFace),
    FaceChoice("flip", "Volets", create = ::FlipFace),
    FaceChoice("words", "En toutes lettres", hasSeconds = false, create = ::WordsFace),
    FaceChoice("garland", "Guirlande", hasSeconds = false, isLively = true, create = ::GarlandFace),
    FaceChoice("footprints", "Pas dans la neige", hasSeconds = false, isLively = true, create = ::FootprintsFace),
    FaceChoice("flaps", "Volets 3D", hasMoods = true, isSolid = true, create = ::FlapsFace),
    FaceChoice("drums", "Rouleaux 3D", hasMoods = true, isSolid = true, create = ::DrumsFace),
    FaceChoice("hands", "Aiguilles 3D", hasMoods = true, isSolid = true, create = ::HandsFace),
    FaceChoice("blocks", "Blocs 3D", hasMoods = true, isSolid = true, create = ::BlocksFace),
    FaceChoice("nixie", "Tubes Nixie", isSolid = true, create = ::NixieFace),
)
