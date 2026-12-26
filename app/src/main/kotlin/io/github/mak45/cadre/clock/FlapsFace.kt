package io.github.mak45.cadre.clock

import android.graphics.Paint
import android.graphics.Typeface
import android.opengl.Matrix
import io.github.mak45.cadre.gl.Material
import io.github.mak45.cadre.gl.Mesh
import io.github.mak45.cadre.gl.Texture
import io.github.mak45.cadre.shape.Motion
import io.github.mak45.cadre.shape.ShapeBuilder
import io.github.mak45.cadre.shape.roundedRect
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Volets en relief : à chaque changement, la moitié haute bascule vers l'avant et retombe. */
class FlapsFace(look: Look) : SolidFace(look) {
    private lateinit var upper: Mesh
    private lateinit var lower: Mesh
    private lateinit var case: Mesh
    private lateinit var axle: Mesh
    private lateinit var clips: Mesh
    private lateinit var cards: Array<Card>

    private val paper =
        if (look.bright) Material(0xFFF4F1EA.toInt(), 0.10f, ink = 0xFF24272E.toInt())
        else Material(0xFF333A47.toInt(), 0.16f, ink = 0xFFF6F2E9.toInt())
    private val inside = if (look.bright) Material(0xFFBDB8AE.toInt(), 0.05f) else Material(0xFF1A1E26.toInt(), 0.10f)
    private val steel = Material(0xFF30343C.toInt(), 0.9f)
    private val colored = Material(look.accent, 0.25f)

    private val digits = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        textSize = TEXTURE * 0.94f
        textScaleX = 0.96f
    }

    override fun create() {
        super.create()
        val half = WIDTH / 2
        val whole = floatArrayOf(-half, -1f, half, 1f) // la texture couvre la carte entière, pas une moitié
        fun flap(outline: FloatArray) = Mesh(
            ShapeBuilder().cut(outline, THICKNESS / 2, 0f, bevel = 0.012f, frame = whole, closeBack = false, bulge = 0.24f).build(),
        )
        upper = flap(roundedRect(-half, SLIT, half, 1f, top = 0.13f, bottom = 0.015f))
        lower = flap(roundedRect(-half, -1f, half, -SLIT, top = 0.015f, bottom = 0.13f))
        case = Mesh(ShapeBuilder().cut(roundedRect(-half + 0.03f, -0.97f, half - 0.03f, 0.97f, 0.12f), -0.16f, -0.55f, 0.03f).build())
        val end = half + 0.11f
        axle = Mesh(
            ShapeBuilder().placed(z = -0.045f, turnZ = 90f) {
                turn(floatArrayOf(0f, -end, 0.035f, -end, 0.045f, -end + 0.01f, 0.045f, end - 0.01f, 0.035f, end, 0f, end), 16)
            }.build(),
        )
        clips = Mesh(
            ShapeBuilder().apply {
                for (side in listOf(-1, 1)) placed(x = side * (half + 0.042f)) {
                    cut(roundedRect(-0.028f, -0.17f, 0.028f, 0.17f, 0.027f), 0.07f, -0.4f, 0.012f)
                }
            }.build(),
        )
        cards = Array(if (look.seconds) 3 else 2) { Card() }
    }

    override fun resize(width: Int, height: Int) =
        if (height > width) frame(width, height, WIDTH * 1.35f, cards.size * PITCH_DOWN + 1.1f)
        else frame(width, height, cards.size * PITCH_ACROSS * 1.13f, HEIGHT * 1.75f)

    override fun show(time: ClockTime, now: Boolean) {
        super.show(time, now)
        cards[0].show(time.hour, now)
        cards[1].show(time.minute, now)
        if (look.seconds) cards[2].show(time.second, now)
    }

    override fun animate(seconds: Float): Motion {
        var falling = false
        for (card in cards) if (card.fall(seconds)) falling = true
        val gliding = camera.animate(seconds)
        return if (falling) Motion.FAST else if (gliding) Motion.SLOW else Motion.NONE
    }

    override fun draw() {
        val raise = if (look.date) 0.24f else 0f
        studio.begin()
        for (i in cards.indices) cards[i].draw(across(i, cards.size, PITCH_ACROSS), down(i, cards.size, PITCH_DOWN) + raise)
        studio.wall()
        for (i in cards.indices) { // chaque carte flotte devant le fond
            val x = across(i, cards.size, PITCH_ACROSS) + 0.18f
            val y = down(i, cards.size, PITCH_DOWN) + raise - 0.24f
            studio.shadow(square, sized(x, y, -0.9f, WIDTH * 1.75f, HEIGHT * 1.7f), if (look.bright) 0.3f else 0.6f)
        }
        caption()
    }

    private inner class Card {
        private var current = Texture(TEXTURE, TEXTURE)
        private var previous = Texture(TEXTURE, TEXTURE)
        private var value = -1

        /** Temps écoulé depuis le départ du volet. */
        private var elapsed = DURATION

        fun show(value: Int, now: Boolean) {
            if (value == this.value) return
            this.value = value
            current = previous.also { previous = current }
            current.paint { it.drawText(if (value < 10) "0$value" else "$value", TEXTURE / 2f, TEXTURE * 0.834f, digits) }
            elapsed = if (now) DURATION else 0f
        }

        fun fall(seconds: Float): Boolean {
            if (elapsed >= DURATION) return false
            elapsed += seconds
            return true
        }

        /** De l'avant vers l'arrière : la puce ne calcule pas ce qui est déjà caché. */
        fun draw(x: Float, y: Float) {
            if (elapsed < DURATION) drawFalling(x, y) else {
                studio.draw(upper, at(x, y, 0f), paper, current)
                studio.draw(lower, model, paper, current)
            }
            for (layer in 1..2) { // les volets suivants
                studio.draw(upper, at(x, y + layer * 0.014f, -layer * 0.055f), inside)
                studio.draw(lower, at(x, y - layer * 0.014f, -layer * 0.055f), inside)
            }
            studio.draw(clips, at(x, y, 0f), colored)
            studio.draw(axle, model, steel)
            studio.draw(case, model, inside)
        }

        private fun drawFalling(x: Float, y: Float) {
            val angle = angle()
            Matrix.rotateM(at(x, y, THICKNESS), 0, angle, 1f, 0f, 0f)
            studio.draw(upper, model, paper, previous)
            Matrix.rotateM(at(x, y, THICKNESS), 0, angle - 180, 1f, 0f, 0f)
            studio.draw(lower, model, paper, current)
            val radians = angle * PI.toFloat() / 180
            // L'ombre du volet descend avec lui : d'abord sur la moitié haute, puis sur la moitié basse.
            val shadow = cos(radians) - sin(radians) * 0.95f
            val blur = 0.04f + 0.3f * sin(radians)
            studio.shade(shadow, blur, below = 0.55f, above = 0f)
            studio.draw(upper, at(x, y, 0f), paper, current)
            studio.shade(shadow, blur, below = 0f, above = 0.55f)
            studio.draw(lower, model, paper, previous)
            studio.shade(0f, 1f, 0f, 0f)
        }

        /** Le volet tombe de plus en plus vite, tape, puis rebondit un peu. */
        private fun angle(): Float {
            val fall = elapsed / FALL
            if (fall < 1f) return 180 * fall * fall
            return 180 - 13 * sin(PI.toFloat() * ((elapsed - FALL) / (DURATION - FALL)).coerceAtMost(1f))
        }
    }

    private companion object {
        const val WIDTH = 1.86f
        const val HEIGHT = 2f
        const val PITCH_ACROSS = WIDTH + 0.3f
        const val PITCH_DOWN = HEIGHT + 0.28f
        const val SLIT = 0.011f // demi-largeur de la fente du milieu
        const val THICKNESS = 0.045f
        const val TEXTURE = 512
        const val FALL = 0.42f
        const val DURATION = 0.58f
    }
}
