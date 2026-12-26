package io.github.mak45.cadre.gl

import android.opengl.Matrix
import io.github.mak45.cadre.shape.Spring
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * L'œil qui regarde la scène, toujours tourné vers son centre.
 *
 * À chaque minute il change un peu de place, puis s'arrête : le relief se voit sans dessiner en continu. S'il est
 * [floating], il se déplace lentement sans jamais s'arrêter.
 */
class Camera(private val floating: Boolean) {
    /** Transforme une position de la scène en position à l'écran. */
    val matrix = FloatArray(16)
    val eye = FloatArray(3)

    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val turn = Spring(0f, stiffness = 9f, damping = 6f, rest = STILL)
    private val lift = Spring(0f, stiffness = 9f, damping = 6f, rest = STILL)
    private var distance = 10f
    private var time = 0f
    private var width = 0f
    private var height = 0f

    /** Débattement en degrés, à gauche et à droite puis en hauteur, et hauteur moyenne. */
    var swing = 10f
    var bob = 3f
    var above = 4f

    /** Se recule assez pour voir [contentWidth] × [contentHeight] autour du centre. */
    fun frame(width: Int, height: Int, contentWidth: Float, contentHeight: Float) {
        this.width = width.toFloat()
        this.height = height.toFloat()
        val aspect = this.width / this.height
        val half = tan(Math.toRadians(FIELD_OF_VIEW / 2.0)).toFloat()
        distance = maxOf(contentHeight, contentWidth / aspect) / 2 / half
        Matrix.perspectiveM(projection, 0, FIELD_OF_VIEW, aspect, distance * 0.3f, distance * 2.5f)
        update()
    }

    /** Choisit la place de cette minute. [now] : y être déjà, sans mouvement. */
    fun show(minuteOfDay: Int, now: Boolean) {
        // L'angle d'or : deux minutes qui se suivent ne sont jamais au même endroit.
        turn.target = sin(minuteOfDay * 2.4f)
        lift.target = cos(minuteOfDay * 1.7f)
        if (!now) return
        turn.stop()
        lift.stop()
        update()
    }

    /** Avance de [seconds]. Renvoie vrai si l'œil bouge encore. */
    fun animate(seconds: Float): Boolean {
        time = (time + seconds) % LOOP
        val moving = turn.step(seconds) or lift.step(seconds)
        if (moving || floating) update()
        return moving || floating
    }

    /** Hauteur de la scène visible à la distance de son centre. */
    val visibleHeight: Float get() = 2 * distance * tan(Math.toRadians(FIELD_OF_VIEW / 2.0)).toFloat()

    private fun update() {
        if (width == 0f) return
        val drift = if (floating) 1f else 0f
        val yaw = Math.toRadians((swing * (turn.value * (1 - drift) + sin(time / PACE_ACROSS) * drift)).toDouble())
        val pitch = Math.toRadians((above + bob * (lift.value * (1 - drift) + sin(time / PACE_UP) * drift)).toDouble())
        eye[0] = (distance * sin(yaw) * cos(pitch)).toFloat()
        eye[1] = (distance * sin(pitch)).toFloat()
        eye[2] = (distance * cos(yaw) * cos(pitch)).toFloat()
        Matrix.setLookAtM(view, 0, eye[0], eye[1], eye[2], 0f, 0f, 0f, 0f, 1f, 0f)
        Matrix.multiplyMM(matrix, 0, projection, 0, view, 0)
    }

    private companion object {
        const val FIELD_OF_VIEW = 26f
        const val STILL = 0.004f // moins d'un quart de pixel

        /** Lenteur du mouvement continu. Les deux se retrouvent au départ après [LOOP] secondes. */
        const val PACE_ACROSS = 7f
        const val PACE_UP = 11f

        /** On repart alors de zéro : compté sans fin, le temps perdrait en précision et l'image sauterait au bout de quelques jours. */
        const val LOOP = 2 * PI.toFloat() * PACE_ACROSS * PACE_UP
    }
}
