package io.github.mak45.cadre.photos

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Calculs de mise à l'échelle d'une photo, sans dépendance Android pour pouvoir les tester. */
object PhotoFit {
    /**
     * Facteur d'agrandissement pour placer une photo [w]×[h] sur un écran [screenW]×[screenH].
     *
     * `cover` remplit l'écran quitte à rogner, `contain` montre la photo entière, `auto` remplit seulement
     * si cela rogne moins d'un quart de la photo (une photo portrait sur un cadre en paysage reste entière).
     */
    fun scale(mode: String, w: Int, h: Int, screenW: Int, screenH: Int): Float {
        val cover = max(screenW / w.toFloat(), screenH / h.toFloat())
        val contain = min(screenW / w.toFloat(), screenH / h.toFloat())
        return when (mode) {
            "cover" -> cover
            "contain" -> contain
            else -> if (contain / cover >= AUTO_KEEP) cover else contain
        }
    }

    /**
     * Réduction à demander au décodeur : la plus grande puissance de 2 qui garde au moins la taille affichée.
     * C'est ce qui évite de déplier une photo de 12 Mpx (48 Mo) en mémoire pour un écran de 1 Mpx.
     */
    fun sampleSize(scale: Float): Int {
        var sample = 1
        while (sample < MAX_SAMPLE && scale * sample * 2 <= 1f + EPSILON) sample *= 2
        return sample
    }

    /** Vrai si la photo laisse des bandes vides sur l'écran. */
    fun leavesGaps(scale: Float, w: Int, h: Int, screenW: Int, screenH: Int): Boolean =
        abs(w * scale - screenW) > 1.5f && w * scale < screenW || abs(h * scale - screenH) > 1.5f && h * scale < screenH

    private const val AUTO_KEEP = 0.75f
    private const val MAX_SAMPLE = 64
    private const val EPSILON = 0.001f
}
