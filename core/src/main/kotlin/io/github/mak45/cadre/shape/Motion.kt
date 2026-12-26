package io.github.mak45.cadre.shape

import kotlin.math.abs

/** Ce qui bouge en ce moment, donc à quel rythme redessiner. */
enum class Motion {
    /** Plus rien : on arrête de dessiner jusqu'au prochain changement d'heure. */
    NONE,

    /** Un mouvement lent : une image sur deux suffit. */
    SLOW,

    /** Un mouvement rapide, toujours bref : toutes les images comptent. */
    FAST,
}

/**
 * Un ressort : [value] rejoint [target] avec de l'élan. Plus [damping] est faible, plus il dépasse avant de revenir.
 *
 * Il s'arrête à [rest] de sa cible. Autant choisir le plus grand écart invisible : la fin d'un mouvement est longue, et
 * chaque image compte.
 */
class Spring(var value: Float, private val stiffness: Float, private val damping: Float, private val rest: Float = 0.0005f) {
    var target = value
    private var speed = 0f

    /** Avance de [seconds]. Renvoie vrai tant que le ressort bouge. */
    fun step(seconds: Float): Boolean {
        var left = minOf(seconds, MAX_STEP)
        while (left > 0f) {
            val step = minOf(left, 0.008f) // de petits pas : le mouvement reste le même si une image tarde
            speed += ((target - value) * stiffness - speed * damping) * step
            value += speed * step
            left -= step
        }
        if (abs(target - value) > rest || abs(speed) > rest * 10) return true
        stop()
        return false
    }

    /** Arrive tout de suite à [target]. */
    fun stop() {
        value = target
        speed = 0f
    }

    private companion object {
        const val MAX_STEP = 0.1f
    }
}

/**
 * Une roue à [size] positions, poussée par un ressort. Elle tourne toujours dans le même sens : après la dernière position
 * vient la première.
 */
class Wheel(private val size: Int, stiffness: Float, damping: Float) {
    /**
     * Le chemin qui reste, négatif puis nul. Un `Float` n'est fin qu'autour de zéro : compté depuis la position 700, le
     * ressort resterait bloqué juste avant sa cible, et l'horloge dessinerait sans fin.
     */
    private val spring = Spring(0f, stiffness, damping)
    private var position = 0

    /** Où en est la roue, en positions. Négatif pendant le passage de la dernière à la première. */
    val value: Float get() = position + spring.value

    /** Part vers [position]. [now] : y être déjà, sans mouvement. */
    fun show(position: Int, now: Boolean) {
        spring.value -= (position - this.position + size) % size
        this.position = position
        if (now) spring.stop()
    }

    /** Avance de [seconds]. Renvoie vrai tant que la roue tourne. */
    fun step(seconds: Float): Boolean = spring.step(seconds)
}

/**
 * Baisse la finesse de l'image quand la puce graphique ne suit pas.
 *
 * Personne ne connaît d'avance la vitesse d'un cadre : on la mesure en dessinant. [scale] ne remonte jamais, sinon
 * l'image changerait sans cesse de netteté.
 */
class FrameGovernor {
    /** Taille de l'image dessinée, rapportée à celle de l'écran. */
    @Volatile
    var scale = 1f
        private set

    /** Images par seconde mesurées pendant la dernière série, ou 0 si rien n'a encore bougé. */
    @Volatile
    var rate = 0
        private set

    private var frames = 0
    private var slow = 0
    private var total = 0f

    /** [milliseconds] : temps passé depuis l'image précédente, pendant une animation. Renvoie vrai si [scale] a baissé. */
    fun record(milliseconds: Float): Boolean {
        frames++
        total += milliseconds
        if (milliseconds > SLOW_MS) slow++
        if (frames < SERIES) return false
        rate = Math.round(1000 * frames / total)
        // Un ralentissement passager ne compte pas : il en faut deux sur trois.
        val lower = slow * 3 > frames * 2 && scale > MIN_SCALE
        if (lower) scale = maxOf(scale * STEP, MIN_SCALE)
        frames = 0
        slow = 0
        total = 0f
        return lower
    }

    private companion object {
        const val SERIES = 40
        const val SLOW_MS = 45f // moins de 22 images par seconde
        const val STEP = 0.8f
        const val MIN_SCALE = 0.5f
    }
}
