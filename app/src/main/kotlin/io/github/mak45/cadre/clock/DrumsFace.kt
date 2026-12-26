package io.github.mak45.cadre.clock

import android.graphics.Paint
import android.graphics.Typeface
import android.opengl.Matrix
import io.github.mak45.cadre.gl.Material
import io.github.mak45.cadre.gl.Mesh
import io.github.mak45.cadre.gl.Texture
import io.github.mak45.cadre.shape.Motion
import io.github.mak45.cadre.shape.ShapeBuilder
import io.github.mak45.cadre.shape.Wheel
import io.github.mak45.cadre.shape.arc
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Rouleaux de compteur : chaque chiffre est gravé sur une roue qui tourne, et sort de l'ombre en arrivant de face. */
class DrumsFace(look: Look) : SolidFace(look) {
    private lateinit var barrel: Mesh
    private lateinit var flanks: Mesh
    private lateinit var ball: Mesh
    private lateinit var strip: Texture
    private val wheels = List(if (look.seconds) 6 else 4) { Wheel(10, stiffness = 70f, damping = 11f) }
    private val pairs = wheels.size / 2

    private val paint =
        if (look.bright) Material(0xFFF6F3EC.toInt(), 0.10f, ink = 0xFF24272E.toInt())
        else Material(0xFF262C38.toInt(), 0.14f, ink = 0xFFFBF6EC.toInt())
    private val steel = Material(if (look.bright) 0xFF9A9A9A.toInt() else 0xFF3A404C.toInt(), 0.7f)
    private val colored = Material(look.accent, 0.35f)

    override fun create() {
        super.create()
        val digits = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            textSize = STRIP / 10f * 0.98f
            textScaleX = 256 / (STRIP / 10f) * CELL / WIDTH // la texture est étirée : on compense
        }
        strip = Texture(256, STRIP).apply {
            // Le 0 en bas : en tournant vers l'avant, la roue fait descendre les chiffres dans l'ordre.
            paint { for (digit in 0..9) it.drawText("$digit", 128f, (9.5f - digit) * STRIP / 10 + digits.textSize * 0.355f, digits) }
        }
        barrel = Mesh(ShapeBuilder().apply { rollOut() }.build())
        val edge = WIDTH / 2
        flanks = Mesh(
            ShapeBuilder().placed(turnZ = 90f) {
                turn(floatArrayOf(0f, -edge, RADIUS - BEVEL, -edge, RADIUS, -edge + BEVEL), SIDES)
                turn(floatArrayOf(RADIUS, edge - BEVEL, RADIUS - BEVEL, edge, 0f, edge), SIDES)
            }.build(),
        )
        ball = Mesh(ShapeBuilder().turn(arc(0f, 0f, 0.085f, -90f, 90f, 10), 20).build())
    }

    /** La bande de chiffres, enroulée. Le 0 est face à la caméra. */
    private fun ShapeBuilder.rollOut() {
        val edge = WIDTH / 2 - BEVEL
        var before = 0
        for (side in 0..SIDES) {
            val turn = side / SIDES.toFloat()
            val angle = (turn - 0.05f) * 2 * PI.toFloat()
            val left = vertex(-edge, RADIUS * sin(angle), RADIUS * cos(angle), 0f, sin(angle), cos(angle), 0f, 1 - turn)
            vertex(edge, RADIUS * sin(angle), RADIUS * cos(angle), 0f, sin(angle), cos(angle), 1f, 1 - turn)
            if (side > 0) quad(before, before + 1, left + 1, left)
            before = left
        }
    }

    override fun resize(width: Int, height: Int) =
        if (height > width) frame(width, height, PAIR * 1.3f, pairs * PITCH_DOWN + 1.6f)
        else frame(width, height, (pairs * PAIR + (pairs - 1) * GAP) * 1.12f, 4.7f)

    override fun show(time: ClockTime, now: Boolean) {
        super.show(time, now)
        for (i in wheels.indices) wheels[i].show(time.digit(i), now)
    }

    override fun animate(seconds: Float): Motion {
        var motion = if (camera.animate(seconds)) Motion.SLOW else Motion.NONE
        for (i in wheels.indices) if (wheels[i].step(seconds)) {
            if (i < 4) motion = Motion.FAST else if (motion == Motion.NONE) motion = Motion.SLOW
        }
        return motion
    }

    override fun draw() {
        studio.begin()
        val raise = if (!look.date) 0f else if (portrait) 0.45f else 0.3f
        val dark = CELL * if (portrait) 1.03f else 1.2f // en portrait, une roue doit avoir disparu avant de toucher la suivante
        for (i in wheels.indices) {
            val x = across(i / 2, pairs, PAIR + GAP) + (i % 2 - 0.5f) * (WIDTH + SPACE)
            val y = down(i / 2, pairs, PITCH_DOWN) + raise
            studio.spot(y, inner = CELL * 0.42f, outer = dark, strength = if (look.bright && !portrait) 0.62f else 0.97f)
            Matrix.rotateM(at(x, y, -RADIUS), 0, wheels[i].value * 36, 1f, 0f, 0f)
            studio.draw(barrel, model, paint, strip)
            studio.draw(flanks, model, steel)
        }
        studio.spot(0f, 1f, 2f, 0f)
        if (!portrait) for (gap in 1 until pairs) {
            val x = across(gap, pairs, PAIR + GAP) - (PAIR + GAP) / 2
            studio.draw(ball, at(x, raise + 0.25f, 0f), colored)
            studio.draw(ball, at(x, raise - 0.25f, 0f), colored)
        }
        studio.wall()
        caption()
    }

    private companion object {
        const val CELL = 1.4f // hauteur d'un chiffre, déroulé
        const val RADIUS = CELL * 10 / (2 * PI.toFloat())
        const val WIDTH = 1.08f
        const val SPACE = 0.05f
        const val PAIR = 2 * WIDTH + SPACE
        const val GAP = 0.42f
        const val PITCH_DOWN = 2.95f
        const val BEVEL = 0.03f
        const val SIDES = 60
        const val STRIP = 4096
    }
}
