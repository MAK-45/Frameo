package io.github.mak45.cadre.clock

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import io.github.mak45.cadre.gl.Material
import io.github.mak45.cadre.gl.Mesh
import io.github.mak45.cadre.gl.Texture
import io.github.mak45.cadre.gl.rgb
import io.github.mak45.cadre.shape.Motion
import io.github.mak45.cadre.shape.ShapeBuilder
import io.github.mak45.cadre.shape.arc
import io.github.mak45.cadre.shape.roundedRect

/** Tubes Nixie : des chiffres de néon qui brillent derrière leur verre, sur un socle en bois sombre. */
class NixieFace(look: Look) : SolidFace(look) {
    private lateinit var base: Mesh
    private lateinit var socket: Mesh
    private lateinit var glass: Mesh
    private lateinit var wires: Texture
    private lateinit var halos: Texture
    private lateinit var gloss: Texture
    private lateinit var wire: List<Mesh>
    private lateinit var halo: List<Mesh>
    private val tubes = Array(if (look.seconds) 6 else 4) { Tube() }
    private val pairs = tubes.size / 2

    private val wood = Material(0xFF2B1C13.toInt(), 0.10f)
    private val steel = Material(0xFF3A3632.toInt(), 0.75f)
    private val neon = rgb(look.accent)
    private val core = FloatArray(3) { 0.45f + 0.55f * neon[it] }
    private val glint = floatArrayOf(0.86f, 0.90f, 1f)

    override fun create() {
        super.create()
        for (i in 0..2) {
            studio.near[i] = 0.055f + neon[i] * 0.07f
            studio.far[i] = 0.012f
        }
        wires = Texture(1024, 512).apply { paint { paintDigits(it, 1024f, 512f, blur = 0f) } }
        halos = Texture(512, 256).apply { paint { paintDigits(it, 512f, 256f, blur = 11f) } }
        gloss = Texture(256, 64).apply { paint(::paintGloss) }
        wire = List(10) { digitPlate(it, 1.36f) }
        halo = List(10) { digitPlate(it, 2.6f) }

        val half = PAIR / 2 + 0.14f
        base = Mesh(ShapeBuilder().cut(roundedRect(-half, -0.58f, half, 0f, 0.07f), 0.78f, -0.78f, 0.03f).build())
        socket = Mesh(ShapeBuilder().turn(floatArrayOf(0.6f, 0f, 0.6f, 0.1f, 0.56f, 0.15f, 0f, 0.16f), 40).build())
        val dome = arc(0f, 1.52f, 0.52f, 0f, 90f, 8)
        glass = Mesh(ShapeBuilder().turn(floatArrayOf(0.52f, 0.1f) + dome, 32, -90f, 90f).build())
    }

    /** Les dix chiffres, sur deux rangées de cinq. Avec [blur], seulement leur halo, deux fois plus petit dans sa case. */
    private fun paintDigits(canvas: Canvas, width: Float, height: Float, blur: Float) {
        val cell = height / 2
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
            textSize = cell * if (blur > 0f) 0.6f else 1.147f
            style = Paint.Style.FILL_AND_STROKE
            strokeWidth = cell * if (blur > 0f) 0.05f else 0.012f
            strokeJoin = Paint.Join.ROUND
            if (blur > 0f) maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
        }
        for (digit in 0..9) canvas.drawText("$digit", (digit % 5 + 0.5f) * width / 5, (digit / 5 + 0.5f) * cell + paint.textSize * 0.355f, paint)
    }

    /** Reflets du verre : ses deux bords, et la fenêtre de la pièce. */
    private fun paintGloss(canvas: Canvas) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val clear = 0x00FFFFFF
        paint.shader = LinearGradient(0f, 0f, 60f, 0f, intArrayOf(0x99FFFFFF.toInt(), 0x22FFFFFF, clear), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 60f, 64f, paint)
        paint.shader = LinearGradient(196f, 0f, 256f, 0f, intArrayOf(clear, 0x22FFFFFF, 0x99FFFFFF.toInt()), null, Shader.TileMode.CLAMP)
        canvas.drawRect(196f, 0f, 256f, 64f, paint)
        paint.shader = null
        paint.color = 0x70FFFFFF
        paint.maskFilter = BlurMaskFilter(2.5f, BlurMaskFilter.Blur.NORMAL)
        canvas.drawRoundRect(62f, 12f, 74f, 52f, 4f, 4f, paint)
    }

    /** Un rectangle haut de [size] qui montre la case du chiffre [digit]. */
    private fun digitPlate(digit: Int, size: Float): Mesh {
        val half = size * 0.4f // une case mesure 0,8 × 1
        val left = digit % 5 / 5f
        val top = digit / 5 / 2f
        return Mesh(
            ShapeBuilder().apply {
                quad(
                    vertex(-half, -size / 2, 0f, 0f, 0f, 1f, left, top + 0.5f), vertex(half, -size / 2, 0f, 0f, 0f, 1f, left + 0.2f, top + 0.5f),
                    vertex(half, size / 2, 0f, 0f, 0f, 1f, left + 0.2f, top), vertex(-half, size / 2, 0f, 0f, 0f, 1f, left, top),
                )
            }.build(),
        )
    }

    override fun resize(width: Int, height: Int) =
        if (height > width) frame(width, height, PAIR * 1.4f, pairs * PITCH_DOWN + 0.5f)
        else frame(width, height, pairs * (PAIR + GAP) * 1.12f, 4.4f)

    override fun show(time: ClockTime, now: Boolean) {
        super.show(time, now)
        for (i in tubes.indices) tubes[i].show(time.digit(i), now)
    }

    override fun animate(seconds: Float): Motion {
        var moving = camera.animate(seconds)
        for (tube in tubes) if (tube.warm(seconds)) moving = true
        return if (moving) Motion.SLOW else Motion.NONE
    }

    override fun draw() {
        studio.begin()
        for (pair in 0 until pairs) {
            studio.draw(base, at(across(pair, pairs, PAIR + GAP), floor(pair), 0f), wood)
            for (side in 0..1) studio.draw(socket, at(tubeX(pair, side), floor(pair), 0f), steel)
        }
        studio.wall(y = 0f)
        for (pair in 0 until pairs) {
            for (side in 0..1) tubes[pair * 2 + side].draw(tubeX(pair, side), floor(pair))
            if (portrait || pair == 0) continue
            val x = across(pair, pairs, PAIR + GAP) - (PAIR + GAP) / 2
            for (y in DOTS) {
                studio.glow(square, sized(x, floor(pair) + y, 0f, 0.9f, 0.9f), studio.haze, neon, 0.35f)
                studio.glow(square, sized(x, floor(pair) + y, 0f, 0.24f, 0.24f), studio.haze, core)
            }
        }
        if (!look.date) return
        if (portrait) date.draw(0f, floor(pairs - 1) - 0.3f, 0.79f, 0.26f, neon) else caption()
    }

    private fun tubeX(pair: Int, side: Int) = across(pair, pairs, PAIR + GAP) + (side - 0.5f) * TUBE

    /** Hauteur du dessus du socle. */
    private fun floor(pair: Int) = down(pair, pairs, PITCH_DOWN) - if (portrait) 0.7f else 0.85f

    private inner class Tube {
        private var digit = 0
        private var before = 0

        /** De 0 à 1 : l'ancien chiffre s'éteint pendant que le nouveau s'allume. */
        private var heat = 1f

        fun show(value: Int, now: Boolean) {
            if (value != digit) {
                before = digit
                digit = value
                heat = 0f
            }
            if (now) heat = 1f
        }

        fun warm(seconds: Float): Boolean {
            if (heat >= 1f) return false
            heat = (heat + seconds * 3.5f).coerceAtMost(1f)
            return true
        }

        fun draw(x: Float, floor: Float) {
            val y = floor + 0.98f
            studio.glow(wire[8], at(x, y, -0.12f), wires, glint, 0.05f) // les fils éteints, derrière
            studio.glow(wire[3], at(x, y, -0.06f), wires, glint, 0.04f)
            if (heat < 1f) light(before, x, y, floor, (1 - heat) * (1 - heat))
            light(digit, x, y, floor, heat)
            studio.glow(glass, at(x, floor, 0f), gloss, glint, 0.62f)
        }

        private fun light(digit: Int, x: Float, y: Float, floor: Float, power: Float) {
            studio.glow(halo[digit], at(x, y, 0f), halos, neon, power)
            studio.glow(wire[digit], at(x, y, 0.02f), wires, core, power)
            studio.glow(square, sized(x, floor - 0.1f, 0.79f, 1.5f, 0.7f), studio.haze, neon, 0.16f * power) // sur le bois
        }
    }

    private companion object {
        const val TUBE = 1.3f // d'un tube au suivant
        const val PAIR = 2 * TUBE
        const val GAP = 0.6f
        const val PITCH_DOWN = 3.3f
        val DOTS = floatArrayOf(0.62f, 1.18f) // hauteurs des deux points
    }
}
