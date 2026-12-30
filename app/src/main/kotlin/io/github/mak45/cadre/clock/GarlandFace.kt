package io.github.mak45.cadre.clock

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import io.github.mak45.cadre.shape.HourLayout
import io.github.mak45.cadre.shape.Motion
import io.github.mak45.cadre.shape.Stroke
import io.github.mak45.cadre.shape.ease
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Un fil électrique et ses ampoules de couleur, accrochés à un mur de planches.
 *
 * Quand un chiffre change, ses ampoules s'éteignent une à une, le fil glisse vers sa nouvelle forme, et elles se rallument.
 * Le mur et les ampoules sont peints une fois pour toutes : une image ne fait que les poser.
 */
class GarlandFace(look: Look) : ClockFace(look) {
    private val date = text("sans-serif-light", look.accent)
    private val shadow = line(Color.argb(150, 0, 0, 0), Paint.Cap.BUTT)
    private val wire = line(Color.rgb(0x10, 0x2A, 0x1A), Paint.Cap.ROUND)
    private val shine = line(Color.rgb(0x34, 0x73, 0x4C), Paint.Cap.ROUND)
    private val twist = line(Color.rgb(0x08, 0x18, 0x0E), Paint.Cap.BUTT)
    private val plain = Paint(Paint.FILTER_BITMAP_FLAG)
    private val glow = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
    private val spot = RectF()

    private var wall: Bitmap? = null
    private var bulbs = emptyArray<Bulb>()
    private var pendant: Bulb? = null
    private var layout = HourLayout(1f, 1f, false)

    private val slots = Array(4) { Slot(it) }
    private val cable = FloatArray((4 * WIRE_PARTS + MAX_SPANS * SPAN_PARTS) * 4)
    private val twists = FloatArray(cable.size)
    private var cableSize = 0

    /** Tous les tours complets en une minute : le temps peut alors revenir à zéro sans que cela se voie. */
    private var turn = 0f

    override val motion: Motion
        get() = if (slots.any { it.moving }) Motion.FAST else if (look.lively) Motion.SLOW else Motion.NONE

    override fun draw(canvas: Canvas, width: Float, height: Float, time: ClockTime) {
        val resized = wall?.let { it.width != width.toInt() || it.height != height.toInt() } ?: true
        if (resized) prepare(width, height)
        val now = SystemClock.uptimeMillis()
        turn = (now % 60_000) / 60_000f * 2 * PI.toFloat()
        var changed = resized
        var waiting = 0
        for (slot in slots) {
            if (slot.show(time.digit(slot.index), now, waiting)) waiting++
            if (slot.moving || slot.wasMoving) changed = true
        }
        if (changed) layCable(width)

        canvas.drawBitmap(wall!!, 0f, 0f, null)
        for (slot in slots) slot.draw(canvas, behind = true)
        drawColon(canvas, behind = true)
        canvas.drawCable(shadow, layout.scale * 1.3f, layout.scale * 2.4f)
        canvas.drawCable(wire, 0f, 0f)
        canvas.drawCable(shine, -layout.scale * 0.2f, -layout.scale * 0.35f)
        canvas.drawLines(twists, 0, cableSize, twist)
        for (slot in slots) slot.draw(canvas, behind = false)
        drawColon(canvas, behind = false)
        if (look.date) {
            date.textSize = minOf(width, height) * 0.055f
            canvas.drawCentered(time.date, width / 2, height * if (layout.stacked) 0.94f else 0.925f, date)
        }
    }

    override fun release() {
        wall?.recycle()
        wall = null
        for (bulb in bulbs) bulb.recycle()
        bulbs = emptyArray()
        pendant?.recycle()
        pendant = null
    }

    override val hasScenery: Boolean get() = true

    override fun prepare(width: Float, height: Float) {
        release()
        layout = HourLayout(width, height, look.date)
        val scale = layout.scale
        shadow.strokeWidth = scale * 1.9f
        wire.strokeWidth = scale * 1.7f
        shine.strokeWidth = scale * 0.75f
        twist.strokeWidth = scale * 0.36f
        wall = paintWall(width.toInt(), height.toInt())
        bulbs = Array(COLORS.size) { Bulb(COLORS[it], scale) }
        pendant = Bulb(look.accent, scale * 1.7f)
    }

    /** Refait tout le fil : un tour par chiffre, et une guirlande qui pend d'un chiffre à l'autre. */
    private fun layCable(width: Float) {
        cableSize = 0
        for (slot in slots) slot.lay()
        val scale = layout.scale
        val perRow = if (layout.stacked) 2 else 4
        for (row in 0 until 4 / perRow) {
            val low = layout.y(row * perRow) + 96 * scale
            var fromX = -5 * scale
            var fromY = low - 34 * scale
            for (i in 0..perRow) {
                val last = i == perRow
                val toX = if (last) width + 5 * scale else slots[row * perRow + i].foot
                val toY = if (last) low - 34 * scale else low
                hang(fromX, fromY, toX, toY, scale * 12)
                fromX = toX
                fromY = toY
            }
        }
    }

    private fun hang(fromX: Float, fromY: Float, toX: Float, toY: Float, sag: Float) {
        var x = fromX
        var y = fromY
        for (i in 1..SPAN_PARTS) {
            val t = i / SPAN_PARTS.toFloat()
            val nextX = fromX + (toX - fromX) * t
            val nextY = fromY + (toY - fromY) * t + 4 * t * (1 - t) * sag
            addWire(x, y, nextX, nextY)
            x = nextX
            y = nextY
        }
    }

    private fun addWire(x: Float, y: Float, nextX: Float, nextY: Float) {
        cable[cableSize] = x
        cable[cableSize + 1] = y
        cable[cableSize + 2] = nextX
        cable[cableSize + 3] = nextY
        // Un petit trait en biais : le fil paraît torsadé.
        val size = layout.scale * 0.95f
        val length = hypot(nextX - x, nextY - y).coerceAtLeast(0.01f)
        val alongX = (nextX - x) / length * size
        val alongY = (nextY - y) / length * size
        twists[cableSize] = x - alongX * 0.6f + alongY * 0.75f
        twists[cableSize + 1] = y - alongY * 0.6f - alongX * 0.75f
        twists[cableSize + 2] = x + alongX * 0.6f - alongY * 0.75f
        twists[cableSize + 3] = y + alongY * 0.6f + alongX * 0.75f
        cableSize += 4
    }

    private fun Canvas.drawCable(paint: Paint, dx: Float, dy: Float) {
        save()
        translate(dx, dy)
        drawLines(cable, 0, cableSize, paint)
        restore()
    }

    /** Deux grosses ampoules de la couleur choisie, pendues à un fil. */
    private fun drawColon(canvas: Canvas, behind: Boolean) {
        val bulb = pendant ?: return
        if (layout.stacked) return
        val scale = layout.scale
        val x = layout.colonX
        val top = layout.y(0)
        if (behind) {
            canvas.drawLine(x, 0f, x, top + 62 * scale, wire)
            canvas.drawLine(x - scale * 0.2f, 0f, x - scale * 0.2f, top + 62 * scale, shine)
        }
        for (i in 0..1) bulb.draw(canvas, behind, x, top + (24 + 36 * i) * scale, PI.toFloat() / 2, 1f, twinkle(90 + i))
    }

    /** Éclat d'une ampoule qui scintille : presque toujours vif, avec un creux de temps en temps, à son propre rythme. */
    private fun twinkle(seed: Int): Float {
        if (!look.lively) return 1f
        val wave = sin(turn * (9 + seed * 7 % 11) + seed * 2.4f)
        return if (wave <= 0) 1f else 1 - 0.55f * wave * wave * wave
    }

    /** Un des quatre chiffres. */
    private inner class Slot(val index: Int) {
        private var digit = -1
        private var stroke = Stroke.DIGITS[0]
        private var previous = stroke
        private var startedAt = 0L

        /** Secondes depuis le changement, telles qu'elles viennent d'être dessinées. */
        private var age = LAST

        val moving get() = age < LAST
        var wasMoving = false
            private set

        /** Où en est le fil entre l'ancienne forme (0) et la nouvelle (1). */
        private val bend get() = ease((age - DARK) / BEND)

        val foot get() = layout.x(index) + mix(previous.foot, stroke.foot, bend) * layout.scale

        /** Renvoie vrai si le chiffre vient de changer. Il attend alors son tour, après les [waiting] autres. */
        fun show(value: Int, now: Long, waiting: Int): Boolean {
            wasMoving = moving
            val changed = value != digit
            if (changed) {
                previous = if (digit < 0) Stroke.DIGITS[value] else stroke
                stroke = Stroke.DIGITS[value]
                startedAt = if (digit < 0) now - 60_000 else now + waiting * 220
                digit = value
            }
            age = ((now - startedAt) / 1000f).coerceIn(0f, LAST)
            return changed
        }

        private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
        private fun x(t: Float) = layout.x(index) + mix(previous.x(t), stroke.x(t), bend) * layout.scale
        private fun y(t: Float) = layout.y(index) + mix(previous.y(t), stroke.y(t), bend) * layout.scale

        fun lay() {
            for (i in 0 until WIRE_PARTS) {
                val t = i / WIRE_PARTS.toFloat()
                val next = (i + 1) / WIRE_PARTS.toFloat()
                addWire(x(t), y(t), x(next), y(next))
            }
        }

        fun draw(canvas: Canvas, behind: Boolean) {
            val before = (previous.length / BULB_GAP).roundToInt()
            val after = (stroke.length / BULB_GAP).roundToInt()
            for (i in 0 until maxOf(before, after)) {
                val from = ((i + 0.5f) / before).coerceAtMost(1f)
                val to = ((i + 0.5f) / after).coerceAtMost(1f)
                val t = mix(from, to, bend)
                val size = mix(if (i < before) 1f else 0f, if (i < after) 1f else 0f, bend)
                if (size < 0.05f) continue
                // Une ampoule ajoutée par le nouveau chiffre arrive éteinte.
                val off = if (i < before) 1 - ((age - i * DARK / before) / 0.12f).coerceIn(0f, 1f) else 0f
                val on = ((age - DARK - BEND - i * LIGHT / after) / 0.12f).coerceIn(0f, 1f)
                val side = if (i % 2 == 0) 1 else -1
                val lean = (i * 37 + index * 11) % 9 / 9f * 0.44f - 0.22f
                val angle = direction(t) + side * PI.toFloat() / 2 + lean
                bulbs[(i + index * 2) % bulbs.size].draw(canvas, behind, x(t), y(t), angle, size, maxOf(off, on) * twinkle(index * 31 + i))
            }
        }

        private fun direction(t: Float): Float {
            val from = previous.angle(t)
            var gap = stroke.angle(t) - from
            if (gap > PI) gap -= 2 * PI.toFloat()
            if (gap < -PI) gap += 2 * PI.toFloat()
            return from + gap * bend
        }
    }

    /** Une ampoule éteinte, la même allumée avec son halo, et la lumière qu'elle jette sur le mur. */
    private inner class Bulb(color: Int, private val scale: Float) {
        private val off = paint(color, lit = false)
        private val on = paint(color, lit = true)
        private val light = Bitmap.createBitmap(LIGHT_SIZE, LIGHT_SIZE, Bitmap.Config.ARGB_8888).also {
            val half = LIGHT_SIZE / 2f
            val paint = Paint().apply {
                shader = RadialGradient(
                    half, half, half, intArrayOf(fade(color, 92), fade(color, 40), fade(color, 11), fade(color, 0)),
                    floatArrayOf(0f, 0.3f, 0.65f, 1f), Shader.TileMode.CLAMP,
                )
            }
            Canvas(it).drawRect(0f, 0f, LIGHT_SIZE.toFloat(), LIGHT_SIZE.toFloat(), paint)
        }

        fun draw(canvas: Canvas, behind: Boolean, x: Float, y: Float, angle: Float, size: Float, power: Float) {
            if (behind) {
                if (power < 0.02f) return
                val middleX = x + cos(angle) * 6 * scale
                val middleY = y + sin(angle) * 6 * scale
                val far = 25 * scale
                spot.set(middleX - far, middleY - far, middleX + far, middleY + far)
                glow.alpha = (power * 255).toInt()
                canvas.drawBitmap(light, null, spot, glow)
                return
            }
            canvas.save()
            canvas.translate(x, y)
            canvas.rotate(angle * 180 / PI.toFloat())
            canvas.scale(size, size)
            if (power < 1f) canvas.drawBitmap(off, -LEFT * scale, -SIDE * scale, null)
            if (power > 0f) {
                plain.alpha = (power * 255).toInt()
                canvas.drawBitmap(on, -LEFT * scale, -SIDE * scale, plain)
            }
            canvas.restore()
        }

        fun recycle() {
            off.recycle()
            on.recycle()
            light.recycle()
        }

        /** L'ampoule est couchée, culot à gauche, et le fil passe à l'origine. */
        private fun paint(color: Int, lit: Boolean): Bitmap {
            val image = Bitmap.createBitmap((24 * scale).toInt(), (2 * SIDE * scale).toInt(), Bitmap.Config.ARGB_8888)
            val canvas = Canvas(image)
            canvas.scale(scale, scale)
            canvas.translate(LEFT, SIDE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            val glass = Path().apply {
                moveTo(3f, -1.5f)
                cubicTo(4.2f, -3.2f, 7.9f, -2.7f, 10.6f, 0f)
                cubicTo(7.9f, 2.7f, 4.2f, 3.2f, 3f, 1.5f)
                close()
            }
            if (lit) {
                paint.shader = RadialGradient(
                    6f, 0f, SIDE, intArrayOf(fade(color, 150), fade(color, 62), fade(color, 0)), floatArrayOf(0f, 0.42f, 1f), Shader.TileMode.CLAMP,
                )
                canvas.drawCircle(6f, 0f, SIDE, paint)
            }
            paint.shader = LinearGradient(0f, -1.5f, 0f, 1.5f, Color.rgb(0x34, 0x73, 0x4C), Color.rgb(0x08, 0x15, 0x0D), Shader.TileMode.CLAMP)
            canvas.drawRect(-0.7f, -1.5f, 3.1f, 1.5f, paint)
            paint.shader = null
            paint.color = Color.argb(100, 0, 0, 0)
            for (i in 0..2) canvas.drawRect(i.toFloat(), -1.5f, i + 0.32f, 1.5f, paint)
            paint.color = Color.BLACK
            paint.shader = if (lit) {
                RadialGradient(5.6f, 0f, 5.4f, intArrayOf(Color.rgb(255, 251, 232), color, color), floatArrayOf(0f, 0.42f, 1f), Shader.TileMode.CLAMP)
            } else {
                RadialGradient(5.6f, -1f, 6f, darken(color, 0.42f), darken(color, 0.16f), Shader.TileMode.CLAMP)
            }
            canvas.drawPath(glass, paint)
            paint.shader = null
            paint.color = Color.argb(if (lit) 190 else 90, 255, 255, 255)
            canvas.drawOval(RectF(4f, -1.9f, 6.5f, -1.1f), paint)
            return image
        }
    }

    private companion object {
        const val WIRE_PARTS = 72
        const val SPAN_PARTS = 24
        const val MAX_SPANS = 6
        const val BULB_GAP = 8.9f
        const val LIGHT_SIZE = 96

        /** Place prise par une ampoule autour du fil, halo compris. */
        const val LEFT = 6f
        const val SIDE = 11f

        /** Durées, en secondes : les ampoules s'éteignent, le fil bouge, les ampoules se rallument. */
        const val DARK = 0.7f
        const val BEND = 0.9f
        const val LIGHT = 1f
        const val LAST = DARK + BEND + LIGHT + 0.15f

        val COLORS = intArrayOf(
            Color.rgb(0xFF, 0x3B, 0x2E), Color.rgb(0xFF, 0xB2, 0x1F), Color.rgb(0x2F, 0xD1, 0x58), Color.rgb(0x2F, 0x8D, 0xFF),
            Color.rgb(0xFF, 0x5F, 0xA8),
        )

        fun line(color: Int, cap: Paint.Cap) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeCap = cap
        }

        fun fade(color: Int, alpha: Int) = (color and 0xFFFFFF) or (alpha shl 24)

        fun darken(color: Int, part: Float) =
            Color.rgb((Color.red(color) * part).toInt(), (Color.green(color) * part).toInt(), (Color.blue(color) * part).toInt())

        /** Des planches sombres, plus noires vers les bords. */
        fun paintWall(width: Int, height: Int): Bitmap {
            val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(image)
            val random = Random(4)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            val unit = minOf(width, height) / 800f
            val plank = 92 * unit
            var top = -14 * unit
            while (top < height) {
                val shade = random.nextInt(7) - 3
                paint.color = Color.rgb(27 + shade, 31 + shade, 34 + shade)
                canvas.drawRect(0f, top, width.toFloat(), top + plank, paint)
                repeat(70) {
                    paint.color = if (random.nextBoolean()) Color.argb(42, 0, 0, 0) else Color.argb(7, 255, 255, 255)
                    paint.strokeWidth = (0.5f + random.nextFloat() * 1.5f) * unit
                    var x = (random.nextFloat() * 1.3f - 0.3f) * width
                    var y = top + (3 + random.nextFloat() * 86) * unit
                    repeat(5) {
                        val nextX = x + (50 + random.nextInt(70)) * unit
                        val nextY = y + (random.nextFloat() - 0.5f) * 3 * unit
                        canvas.drawLine(x, y, nextX, nextY, paint)
                        x = nextX
                        y = nextY
                    }
                }
                paint.color = Color.argb(165, 0, 0, 0)
                canvas.drawRect(0f, top + plank - 2 * unit, width.toFloat(), top + plank + unit, paint)
                paint.color = Color.argb(13, 255, 255, 255)
                canvas.drawRect(0f, top + plank + unit, width.toFloat(), top + plank + 2 * unit, paint)
                top += plank
            }
            val far = maxOf(width, height) * 0.66f
            paint.shader = RadialGradient(
                width / 2f, height / 2f, far, intArrayOf(0, 0, Color.argb(165, 0, 0, 0)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            return image
        }
    }
}
