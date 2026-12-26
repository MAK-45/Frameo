package io.github.mak45.cadre.weather

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Dessine les pictogrammes météo au trait plein, à n'importe quelle taille et sans aucun fichier image. */
class WeatherIcon {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val path = Path()

    /** Dessine [sky] dans un carré de côté [size] dont le centre est ([x], [y]). */
    fun draw(canvas: Canvas, sky: Sky, isDay: Boolean, x: Float, y: Float, size: Float) {
        val s = size / 2
        when (sky) {
            Sky.CLEAR -> if (isDay) sun(canvas, x, y, s * 0.42f, rays = true) else moon(canvas, x, y, s * 0.62f)
            Sky.PARTLY_CLOUDY -> {
                if (isDay) sun(canvas, x + s * 0.3f, y - s * 0.3f, s * 0.3f, rays = true)
                else moon(canvas, x + s * 0.35f, y - s * 0.35f, s * 0.4f)
                cloud(canvas, x - s * 0.1f, y + s * 0.2f, s * 0.78f, LIGHT_CLOUD)
            }
            Sky.CLOUDY -> {
                cloud(canvas, x + s * 0.25f, y - s * 0.2f, s * 0.65f, DARK_CLOUD)
                cloud(canvas, x - s * 0.08f, y + s * 0.12f, s * 0.85f, LIGHT_CLOUD)
            }
            Sky.FOG -> {
                cloud(canvas, x, y - s * 0.2f, s * 0.8f, LIGHT_CLOUD)
                line.color = DARK_CLOUD
                line.strokeWidth = s * 0.1f
                for (i in 0..1) {
                    val lineY = y + s * (0.45f + i * 0.27f)
                    canvas.drawLine(x - s * (0.6f - i * 0.15f), lineY, x + s * (0.6f - i * 0.15f), lineY, line)
                }
            }
            Sky.DRIZZLE, Sky.RAIN -> {
                cloud(canvas, x, y - s * 0.22f, s * 0.85f, if (sky == Sky.RAIN) DARK_CLOUD else LIGHT_CLOUD)
                line.color = RAIN
                line.strokeWidth = s * 0.09f
                val length = if (sky == Sky.RAIN) 0.34f else 0.14f
                for (i in -1..1) {
                    val dropX = x + s * 0.36f * i
                    canvas.drawLine(dropX, y + s * 0.42f, dropX - s * length * 0.35f, y + s * (0.42f + length), line)
                }
            }
            Sky.SNOW -> {
                cloud(canvas, x, y - s * 0.22f, s * 0.85f, LIGHT_CLOUD)
                fill.color = Color.WHITE
                for (i in -1..1) canvas.drawCircle(x + s * 0.36f * i, y + s * (if (i == 0) 0.74f else 0.52f), s * 0.08f, fill)
            }
            Sky.STORM -> {
                cloud(canvas, x, y - s * 0.22f, s * 0.85f, DARK_CLOUD)
                fill.color = SUN
                path.rewind()
                path.moveTo(x + s * 0.1f, y + s * 0.16f)
                path.lineTo(x - s * 0.24f, y + s * 0.56f)
                path.lineTo(x - s * 0.02f, y + s * 0.56f)
                path.lineTo(x - s * 0.12f, y + s * 0.92f)
                path.lineTo(x + s * 0.26f, y + s * 0.44f)
                path.lineTo(x + s * 0.04f, y + s * 0.44f)
                path.close()
                canvas.drawPath(path, fill)
            }
        }
    }

    private fun sun(canvas: Canvas, x: Float, y: Float, radius: Float, rays: Boolean) {
        fill.color = SUN
        canvas.drawCircle(x, y, radius, fill)
        if (!rays) return
        line.color = SUN
        line.strokeWidth = radius * 0.2f
        for (i in 0 until 8) {
            val dx = cos(i * PI / 4).toFloat()
            val dy = sin(i * PI / 4).toFloat()
            canvas.drawLine(x + dx * radius * 1.4f, y + dy * radius * 1.4f, x + dx * radius * 1.85f, y + dy * radius * 1.85f, line)
        }
    }

    private fun moon(canvas: Canvas, x: Float, y: Float, radius: Float) {
        // Croissant : un disque moins un disque décalé.
        fill.color = MOON
        path.rewind()
        path.addCircle(x, y, radius, Path.Direction.CW)
        cutout.rewind()
        cutout.addCircle(x + radius * 0.5f, y - radius * 0.35f, radius * 0.85f, Path.Direction.CW)
        path.op(cutout, Path.Op.DIFFERENCE)
        canvas.drawPath(path, fill)
    }

    private val cutout = Path()

    /** Nuage de largeur totale 2 × [r]. */
    private fun cloud(canvas: Canvas, x: Float, y: Float, r: Float, color: Int) {
        fill.color = color
        path.rewind()
        path.addCircle(x - r * 0.55f, y + r * 0.12f, r * 0.38f, Path.Direction.CW)
        path.addCircle(x - r * 0.08f, y - r * 0.2f, r * 0.5f, Path.Direction.CW)
        path.addCircle(x + r * 0.5f, y + r * 0.05f, r * 0.42f, Path.Direction.CW)
        path.addRect(x - r * 0.55f, y, x + r * 0.5f, y + r * 0.48f, Path.Direction.CW)
        canvas.drawPath(path, fill)
    }

    private companion object {
        val SUN = Color.rgb(0xFF, 0xC8, 0x57)
        val MOON = Color.rgb(0xE8, 0xE4, 0xD0)
        val LIGHT_CLOUD = Color.rgb(0xDD, 0xE4, 0xEC)
        val DARK_CLOUD = Color.rgb(0x93, 0xA1, 0xB3)
        val RAIN = Color.rgb(0x6C, 0xB8, 0xFF)
    }
}
