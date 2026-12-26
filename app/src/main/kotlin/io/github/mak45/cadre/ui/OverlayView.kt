package io.github.mak45.cadre.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import io.github.mak45.cadre.CadreApp
import io.github.mak45.cadre.clock.ClockView
import io.github.mak45.cadre.weather.WeatherIcon
import io.github.mak45.cadre.weather.degrees
import java.util.Calendar

/** Heure et météo en petit dans un coin des photos. Redessiné une fois par minute. */
class OverlayView(context: Context, private val app: CadreApp) : View(context) {
    private val icon = WeatherIcon()
    private val time = paint("sans-serif-light")
    private val small = paint("sans-serif")
    private val onWeather: () -> Unit = { invalidate() }
    private val tick = Runnable { start() }

    /** Affiche l'overlay et le tient à jour, jusqu'à [stop]. */
    fun start() {
        visibility = VISIBLE
        app.weather.removeListener(onWeather)
        app.weather.addListener(onWeather)
        invalidate()
        app.main.removeCallbacks(tick)
        app.main.postDelayed(tick, 60_000 - System.currentTimeMillis() % 60_000 + 5)
    }

    fun stop() {
        visibility = GONE
        app.weather.removeListener(onWeather)
        app.main.removeCallbacks(tick)
    }

    override fun onDraw(canvas: Canvas) {
        val settings = app.store.current["overlay"]
        val weather = if (settings.on("weather")) app.weather.current else null
        val showClock = settings.on("clock")
        val position = settings.text("position")
        val unit = minOf(width, height).toFloat()
        val margin = unit * 0.05f
        val timeSize = unit * 0.13f
        val lineSize = unit * 0.042f
        time.textSize = timeSize
        small.textSize = lineSize

        val right = position.endsWith("right")
        time.textAlign = if (right) Paint.Align.RIGHT else Paint.Align.LEFT
        small.textAlign = time.textAlign
        val x = if (right) width - margin else margin
        val lines = (if (showClock) 1 else 0) + if (weather != null) 1 else 0
        val total = (if (showClock) timeSize * 0.8f + lineSize * 1.7f else 0f) + if (weather != null) lineSize * 1.5f else 0f
        if (lines == 0) return
        var y = if (position.startsWith("top")) margin else height - margin - total

        if (showClock) {
            val zone = app.zone
            val now = Calendar.getInstance(zone).apply { timeInMillis = System.currentTimeMillis() }
            y += timeSize * 0.8f
            canvas.drawText("%02d:%02d".format(now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE)), x, y, time)
            y += lineSize * 1.5f
            canvas.drawText(ClockView.frenchDate(now.timeInMillis, zone), x, y, small)
            y += lineSize * 0.2f
        }
        if (weather != null) {
            val label = "${degrees(weather.temperature)}  ${weather.description}"
            val iconSize = lineSize * 1.5f
            y += lineSize * 1.3f
            val textX = if (right) x else x + iconSize * 1.25f
            val iconX = if (right) x - small.measureText(label) - iconSize * 0.75f else x + iconSize / 2
            icon.draw(canvas, weather.sky, weather.isDay, iconX, y - lineSize * 0.35f, iconSize)
            canvas.drawText(label, textX, y, small)
        }
    }

    private fun paint(family: String) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Typeface.create(family, Typeface.NORMAL)
        color = Color.WHITE
        setShadowLayer(10f, 0f, 1f, Color.argb(190, 0, 0, 0)) // lisible aussi sur une photo claire
    }
}
