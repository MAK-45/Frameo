package io.github.mak45.cadre.clock

import android.graphics.Canvas
import android.graphics.Paint
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Cadran à aiguilles, sans chiffres. */
class AnalogFace(look: Look) : ClockFace(look) {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val date = text("sans-serif-light", FAINT)

    override fun draw(canvas: Canvas, width: Float, height: Float, time: ClockTime) {
        val radius = minOf(width, height) * 0.44f
        val x = width / 2
        val y = height / 2

        for (tick in 0 until 60) {
            val isHour = tick % 5 == 0
            stroke.color = if (isHour) INK else FAINT and 0x60FFFFFF
            stroke.strokeWidth = radius * if (isHour) 0.018f else 0.008f
            hand(canvas, x, y, tick / 60f, radius * if (isHour) 0.88f else 0.94f, radius)
        }
        if (look.date) {
            date.textSize = radius * 0.1f
            canvas.drawCentered(time.date, x, y + radius * 0.45f, date)
        }

        val minutes = time.minute + if (look.seconds) time.second / 60f else 0f
        stroke.color = INK
        stroke.strokeWidth = radius * 0.05f
        hand(canvas, x, y, (time.hour % 12 + minutes / 60f) / 12f, -radius * 0.1f, radius * 0.52f)
        stroke.strokeWidth = radius * 0.032f
        hand(canvas, x, y, minutes / 60f, -radius * 0.1f, radius * 0.8f)
        if (look.seconds) {
            stroke.color = look.accent
            stroke.strokeWidth = radius * 0.012f
            hand(canvas, x, y, time.second / 60f, -radius * 0.18f, radius * 0.86f)
        }
        dot.color = look.accent
        canvas.drawCircle(x, y, radius * 0.04f, dot)
    }

    /** Trait partant du centre, à la fraction de tour [turn] (0 = midi), de [from] à [to]. */
    private fun hand(canvas: Canvas, x: Float, y: Float, turn: Float, from: Float, to: Float) {
        val angle = turn * 2 * PI
        val dx = sin(angle).toFloat()
        val dy = -cos(angle).toFloat()
        canvas.drawLine(x + dx * from, y + dy * from, x + dx * to, y + dy * to, stroke)
    }
}
