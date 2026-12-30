package io.github.mak45.cadre.clock

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import io.github.mak45.cadre.shape.Motion

/** Affichage à volets, comme les anciens panneaux de gare. Les volets ne basculent qu'au changement de minute. */
class FlipFace(look: Look) : ClockFace(look) {
    private val digits = text("sans-serif-condensed", INK)
    private val date = text("sans-serif-light", look.accent)
    private val card = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val flaps = List(3) { Flap() }

    override val motion: Motion get() = if (flaps.any { it.moving }) Motion.FAST else Motion.NONE

    override fun draw(canvas: Canvas, width: Float, height: Float, time: ClockTime) {
        val values = listOfNotNull(time.hour, time.minute, time.second.takeIf { look.seconds })
        val stacked = height > width
        val columns = if (stacked) 1 else values.size
        val rows = if (stacked) values.size else 1
        val room = if (look.date) 0.8f else 0.92f
        val gap = minOf(width, height) * 0.03f
        val size = minOf(
            (width * 0.92f - gap * (columns - 1)) / columns / CARD_RATIO, (height * room - gap * (rows - 1)) / rows,
        )
        val cardWidth = size * CARD_RATIO
        val left = (width - columns * cardWidth - (columns - 1) * gap) / 2
        val top = (height * room - rows * size - (rows - 1) * gap) / 2 + height * 0.04f
        digits.fit("00", cardWidth * 0.86f, size * 0.62f)

        values.forEachIndexed { i, value ->
            val x = left + if (stacked) 0f else i * (cardWidth + gap)
            val y = top + if (stacked) i * (size + gap) else 0f
            box.set(x, y, x + cardWidth, y + size)
            flaps[i].draw(canvas, two(value))
        }
        if (look.date) {
            date.textSize = minOf(width, height) * 0.06f
            canvas.drawCentered(time.date, width / 2, height * 0.93f, date)
        }
    }

    /** Un volet : garde l'ancienne valeur le temps de basculer vers la nouvelle. */
    private inner class Flap {
        private var shown = ""
        private var previous = ""
        private var startedAt = 0L

        /** Avancement tel qu'il vient d'être dessiné : on continue tant que la position finale n'a pas été montrée. */
        private var turn = 1f

        val moving: Boolean get() = turn < 1f

        fun draw(canvas: Canvas, value: String) {
            if (value != shown) {
                previous = shown
                shown = value
                startedAt = SystemClock.uptimeMillis()
            }
            turn = if (previous.isEmpty()) 1f else ((SystemClock.uptimeMillis() - startedAt) / FLIP_MS).coerceIn(0f, 1f)
            half(canvas, shown, top = true, squash = 1f)
            half(canvas, if (turn < 1f) previous else shown, top = false, squash = 1f)
            // Première moitié du mouvement : le haut de l'ancienne valeur tombe. Seconde : le bas de la nouvelle arrive.
            if (turn < 0.5f) half(canvas, previous, top = true, squash = 1 - turn * 2)
            if (turn in 0.5f..0.999f) half(canvas, shown, top = false, squash = turn * 2 - 1)
        }

        private fun half(canvas: Canvas, value: String, top: Boolean, squash: Float) {
            val middle = box.centerY()
            val gap = box.height() * 0.006f
            canvas.save()
            canvas.scale(1f, squash, box.centerX(), middle)
            if (top) canvas.clipRect(box.left, box.top, box.right, middle - gap)
            else canvas.clipRect(box.left, middle + gap, box.right, box.bottom)
            card.color = if (top) TOP else BOTTOM
            val corner = box.height() * 0.07f
            canvas.drawRoundRect(box, corner, corner, card)
            canvas.drawCentered(value, box.centerX(), middle, digits)
            canvas.restore()
        }
    }

    private companion object {
        const val CARD_RATIO = 0.95f
        const val FLIP_MS = 420f
        val TOP = Color.rgb(0x24, 0x29, 0x33)
        val BOTTOM = Color.rgb(0x1B, 0x1F, 0x27)
    }
}
