package io.github.mak45.cadre.clock

import android.graphics.Canvas
import android.graphics.Paint

/** L'heure écrite en français : « Il est dix heures et quart ». */
class WordsFace(look: Look) : ClockFace(look) {
    private val plain = text("sans-serif-light", FAINT, Paint.Align.LEFT)
    private val strong = text("sans-serif", INK, Paint.Align.LEFT)
    private val date = text("sans-serif-light", look.accent, Paint.Align.LEFT)

    override fun draw(canvas: Canvas, width: Float, height: Float, time: ClockTime) {
        // Une ligne pour l'heure (« dix heures », « midi »), une pour les minutes.
        val words = FrenchTime.words(time.hour, time.minute).drop(2)
        val hourWords = if (words.getOrNull(1)?.startsWith("heure") == true) 2 else 1
        val lines = listOf(
            "Il est", words.take(hourWords).joinToString(" "), words.drop(hourWords).joinToString(" "),
        ).filter { it.isNotEmpty() }

        val left = width * 0.1f
        // Taille constante d'une heure à l'autre : calculée sur la ligne la plus longue possible.
        strong.fit("moins vingt-cinq", width * 0.8f, height * 0.2f)
        plain.textSize = strong.textSize
        val step = strong.textSize * 1.12f
        val used = lines.size * step + if (look.date) step * 0.7f else 0f
        var y = (height - used) / 2 + step / 2
        lines.forEachIndexed { i, line ->
            canvas.drawCentered(line, left, y, if (i == 0) plain else strong)
            y += step
        }
        if (look.date) {
            date.textSize = strong.textSize * 0.36f
            canvas.drawCentered(time.date, left + date.textSize * 0.1f, y, date)
        }
    }
}
