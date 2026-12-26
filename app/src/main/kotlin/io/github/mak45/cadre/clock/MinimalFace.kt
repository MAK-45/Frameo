package io.github.mak45.cadre.clock

import android.graphics.Canvas
import android.graphics.Paint

/** Grands chiffres fins ; les secondes sont une ligne qui se remplit. */
class MinimalFace(look: Look) : ClockFace(look) {
    private val digits = text("sans-serif-thin", INK)
    private val date = text("sans-serif-light", look.accent)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    override fun draw(canvas: Canvas, width: Float, height: Float, time: ClockTime) {
        val unit = minOf(width, height)
        val center = height * if (look.date || look.seconds) 0.44f else 0.5f
        digits.fit("00:00", width * 0.78f, height * 0.46f)
        canvas.drawCentered("${two(time.hour)}:${two(time.minute)}", width / 2, center, digits)

        var y = center + digits.textSize * 0.56f
        if (look.seconds) {
            val half = width * 0.18f
            line.strokeWidth = unit * 0.004f
            line.color = FAINT and 0x40FFFFFF
            canvas.drawLine(width / 2 - half, y, width / 2 + half, y, line)
            line.color = look.accent
            canvas.drawLine(width / 2 - half, y, width / 2 - half + 2 * half * time.second / 59f, y, line)
            y += unit * 0.03f
        }
        if (look.date) {
            date.textSize = unit * 0.062f
            canvas.drawCentered(time.date, width / 2, y + unit * 0.05f, date)
        }
    }
}
