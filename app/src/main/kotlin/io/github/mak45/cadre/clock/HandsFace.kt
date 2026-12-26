package io.github.mak45.cadre.clock

import android.graphics.Canvas
import android.graphics.Paint
import android.opengl.Matrix
import io.github.mak45.cadre.gl.Material
import io.github.mak45.cadre.gl.Mesh
import io.github.mak45.cadre.gl.Texture
import io.github.mak45.cadre.shape.Motion
import io.github.mak45.cadre.shape.ShapeBuilder
import io.github.mak45.cadre.shape.Wheel
import io.github.mak45.cadre.shape.circle
import io.github.mak45.cadre.shape.roundedRect

/** Une vraie montre : lunette et index en métal, aiguilles qui projettent leur ombre sur le cadran. */
class HandsFace(look: Look) : SolidFace(look) {
    private lateinit var dial: Mesh
    private lateinit var bezel: Mesh
    private lateinit var markers: Mesh
    private lateinit var hub: Mesh
    private lateinit var track: Texture
    private lateinit var hands: Array<Hand>
    private var sweep = 0f

    private val enamel =
        if (look.bright) Material(0xFFF5F2EA.toInt(), 0.05f, ink = 0xFF3A3D45.toInt())
        else Material(0xFF1D2430.toInt(), 0.10f, ink = 0xFFB9BDC6.toInt())
    private val steel = if (look.bright) Material(0xFF43474F.toInt(), 0.55f) else Material(0xFF6B717D.toInt(), 0.85f)
    private val colored = Material(look.accent, 0.2f)

    override fun create() {
        super.create()
        track = Texture(1024, 1024).apply { paint(::paintTrack) }
        dial = Mesh(ShapeBuilder().cut(circle(0f, 0f, 2f, 96), 0f, -0.2f, closeBack = false, bulge = 0.12f).build())
        bezel = Mesh(
            ShapeBuilder().placed(turnX = 90f) { // couché : son axe pointe vers la caméra
                turn(floatArrayOf(2.26f, -0.4f, 2.3f, -0.34f, 2.3f, 0.1f, 2.25f, 0.18f, 2.13f, 0.2f, 1.98f, 0f), 96)
            }.build(),
        )
        markers = Mesh(
            ShapeBuilder().apply {
                for (hour in 0 until 12) placed(turnZ = -30f * hour) {
                    val (half, inner) = if (hour % 3 == 0) 0.055f to 1.3f else 0.03f to 1.45f
                    cut(roundedRect(-half, inner, half, 1.72f, 0.012f), 0.07f, 0f, 0.022f, closeBack = false)
                }
            }.build(),
        )
        hub = Mesh(
            ShapeBuilder().placed(turnX = 90f) {
                turn(floatArrayOf(0.12f, 0f, 0.12f, 0.3f, 0.1f, 0.33f, 0f, 0.34f), 32)
            }.build(),
        )
        hands = listOfNotNull(
            Hand(Wheel(720, 40f, 9f), degrees = 0.5f, half = 0.075f, length = 1.12f, height = 0.13f),
            Hand(Wheel(60, 60f, 10f), degrees = 6f, half = 0.055f, length = 1.64f, height = 0.19f),
            if (look.seconds) Hand(Wheel(60, 320f, 20f), degrees = 6f, half = 0.014f, length = 1.74f, height = 0.25f) else null,
        ).toTypedArray()
    }

    /** Les minutes, imprimées tout autour. Le cadran, large de 4, couvre toute l'image. */
    private fun paintTrack(canvas: Canvas) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (minute in 0 until 60) {
            val half = if (minute % 5 == 0) 3.5f else 1.8f
            canvas.drawRoundRect(512f - half, 30f, 512f + half, if (minute % 5 == 0) 56f else 50f, half, half, paint)
            canvas.rotate(6f, 512f, 512f)
        }
    }

    override fun resize(width: Int, height: Int) = frame(width, height, 5.1f, 5.1f)

    override fun show(time: ClockTime, now: Boolean) {
        super.show(time, now)
        hands[0].wheel.show(time.hour % 12 * 60 + time.minute, now)
        hands[1].wheel.show(time.minute, now)
        if (!look.seconds) return
        hands[2].wheel.show(time.second, now || look.floating)
        sweep = 0f
    }

    override fun animate(seconds: Float): Motion {
        var moving = camera.animate(seconds)
        for (hand in hands) if (hand.wheel.step(seconds)) moving = true
        if (look.floating) sweep = (sweep + seconds).coerceAtMost(1f) // la trotteuse glisse au lieu de battre
        return if (moving) Motion.SLOW else Motion.NONE
    }

    override fun draw() {
        studio.begin()
        for (i in hands.indices) hands[i].draw(sweep = if (i == 2) sweep else 0f)
        studio.draw(hub, at(0f, 0f, 0f), if (look.seconds) colored else steel)
        studio.draw(markers, model, steel)
        studio.draw(bezel, model, steel)
        studio.shade(1.8f, 0.4f, below = 0f, above = 0.45f) // la lunette fait de l'ombre au sommet du cadran
        studio.draw(dial, model, enamel, track)
        studio.shade(0f, 1f, 0f, 0f)
        studio.wall()
        studio.shadow(square, sized(0.35f, -0.5f, -0.9f, 7.6f, 7.6f), if (look.bright) 0.35f else 0.7f)
        if (look.date) date.draw(0f, -0.72f, 0.012f, 0.29f, enamel.ink)
        for (i in hands.indices) hands[i].drawShadow(sweep = if (i == 2) sweep else 0f)
    }

    /** [degrees] : angle d'une position de la roue. [half] : demi-largeur. [height] : distance au cadran. */
    private inner class Hand(
        val wheel: Wheel, private val degrees: Float, private val half: Float, private val length: Float, private val height: Float,
    ) {
        private val thin = half < 0.03f
        private val tail = if (thin) 0.5f else 0.28f
        private val body = Mesh(
            ShapeBuilder().apply {
                cut(roundedRect(-half, -tail, half, length, half), height, height - 0.045f, if (thin) 0.006f else 0.024f, closeBack = false)
                if (thin) cut(circle(0f, -0.36f, 0.065f, 24), height, height - 0.045f, 0.01f, closeBack = false)
            }.build(),
        )

        /** Le trait de couleur au milieu de l'aiguille. */
        private val inlay = Mesh(
            ShapeBuilder().cut(
                roundedRect(-half * 0.42f, 0.36f, half * 0.42f, length - half * 1.3f, half * 0.42f),
                height + 0.004f, height - 0.01f, 0.003f, closeBack = false,
            ).build(),
        )

        private fun turned(x: Float, y: Float, z: Float, sweep: Float): FloatArray {
            Matrix.rotateM(at(x, y, z), 0, -(wheel.value + sweep) * degrees, 0f, 0f, 1f)
            return model
        }

        fun draw(sweep: Float) {
            studio.draw(body, turned(0f, 0f, 0f, sweep), if (thin) colored else steel)
            if (!thin) studio.draw(inlay, model, colored)
        }

        /** L'ombre s'écarte de l'aiguille d'autant plus que celle-ci est haute. */
        fun drawShadow(sweep: Float) {
            turned(0.515f * height, -0.957f * height, 0.01f, sweep)
            Matrix.translateM(model, 0, 0f, (length - tail) / 2, 0f)
            Matrix.scaleM(model, 0, half * 3.4f + 0.11f, (length + tail) * 1.5f, 1f)
            studio.shadow(square, model, if (look.bright) 0.4f else 0.75f)
        }
    }
}
