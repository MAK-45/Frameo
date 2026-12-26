package io.github.mak45.cadre.scenes

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import io.github.mak45.cadre.CadreApp
import io.github.mak45.cadre.config.Option
import io.github.mak45.cadre.config.Choice
import io.github.mak45.cadre.config.Screen
import io.github.mak45.cadre.engine.Scene
import io.github.mak45.cadre.engine.ScreenType
import io.github.mak45.cadre.weather.DayForecast
import io.github.mak45.cadre.weather.HourForecast
import io.github.mak45.cadre.weather.Weather
import io.github.mak45.cadre.weather.WeatherIcon
import io.github.mak45.cadre.weather.degrees
import java.text.SimpleDateFormat
import java.util.Locale

val WeatherType = ScreenType(
    id = "weather",
    label = "Météo",
    about = "Temps actuel, prochaines heures et prochains jours.",
    icon = "M7.5 19 A4 4 0 0 1 7.2 11 A5.5 5.5 0 0 1 17.6 11.8 A3.7 3.7 0 0 1 17.3 19 Z M4.4 9.6 A4.2 4.2 0 0 1 9.6 5 M6.8 2.4 L6.8 1.4 M2.6 4.8 L1.8 4.2 M11 3.8 L11.6 3",
    fields = listOf(
        Choice(
            "detail", "Prévisions",
            listOf(Option("all", "Heures et jours"), Option("days", "Jours seulement")),
            default = "all",
        ),
    ),
    missing = { app, _ ->
        when {
            !app.store.current["weather"].place("place").isSet -> "Choisis ta ville dans les réglages météo."
            app.weather.current == null -> "Météo indisponible : le cadre n'a pas accès à Internet."
            else -> null
        }
    },
    create = ::WeatherScene,
)

class WeatherScene(context: Context, app: CadreApp, screen: Screen) : Scene(context, app, screen) {
    override val view = WeatherView(context, showHours = screen.values.text("detail") == "all")
    private val onWeather = { view.weather = app.weather.current ?: view.weather }

    override fun start() {
        app.weather.addListener(onWeather)
        onWeather()
    }

    override fun stop() = app.weather.removeListener(onWeather)
}

class WeatherView(context: Context, private val showHours: Boolean) : View(context) {
    var weather: Weather? = null
        set(value) {
            field = value
            invalidate()
        }

    private val icon = WeatherIcon()
    private val background = Paint()
    private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val thin = Typeface.create("sans-serif-thin", Typeface.NORMAL)
    private val light = Typeface.create("sans-serif-light", Typeface.NORMAL)
    private val shortDay = SimpleDateFormat("EEE", Locale.FRANCE)
    private val fullDay = SimpleDateFormat("EEEE", Locale.FRANCE)
    private val dayDate = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        background.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(), Color.rgb(0x14, 0x1E, 0x30), Color.rgb(0x0A, 0x0E, 0x16), Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), background)
        val weather = weather ?: return
        if (height > width) drawPortrait(canvas, weather) else drawLandscape(canvas, weather)
    }

    private fun drawLandscape(canvas: Canvas, weather: Weather) {
        val w = width.toFloat()
        val h = height.toFloat()
        val margin = h * MARGIN
        drawNow(canvas, weather, h)
        drawDetails(canvas, weather, w - margin, margin + h * 0.075f, h, Paint.Align.RIGHT)

        val top = margin + h * 0.36f
        val rowHeight = (h - top - margin * 0.6f) / if (showHours) 2 else 1
        if (showHours) drawHours(canvas, weather.hours.take(8), top + rowHeight / 2, rowHeight * 0.78f)
        val days = weather.days.take(MAX_DAYS)
        val y = top + rowHeight * if (showHours) 1.5f else 0.5f
        columns(days.size) { i, x, columnWidth -> drawDay(canvas, days[i], i == 0, x, y, columnWidth, rowHeight * 0.84f) }
    }

    /** Plus haut que large : les détails passent sous la température, et les jours deviennent une liste. */
    private fun drawPortrait(canvas: Canvas, weather: Weather) {
        val w = width.toFloat()
        val h = height.toFloat()
        val margin = w * MARGIN
        drawNow(canvas, weather, w)
        drawDetails(canvas, weather, margin, margin + w * 0.42f, w * 1.1f, Paint.Align.LEFT)

        var top = margin + w * 0.63f
        if (showHours) {
            val rowHeight = w * 0.25f
            // Une heure sur deux : la largeur ne permet que six colonnes.
            drawHours(canvas, weather.hours.filterIndexed { i, _ -> i % 2 == 0 }.take(6), top + rowHeight / 2, rowHeight)
            top += rowHeight + margin
        }
        val days = weather.days.take(MAX_DAYS)
        val lineHeight = (h - margin - top) / days.size.coerceAtLeast(1)
        days.forEachIndexed { i, day -> drawDayLine(canvas, day, i == 0, top + lineHeight * (i + 0.5f), lineHeight) }
    }

    /** [unit] : petit côté de l'écran, auquel toutes les tailles se rapportent. */
    private fun drawNow(canvas: Canvas, weather: Weather, unit: Float) {
        val iconSize = unit * 0.3f
        val left = unit * MARGIN
        val centerY = left + iconSize / 2
        icon.draw(canvas, weather.sky, weather.isDay, left + iconSize / 2, centerY, iconSize)
        write(canvas, degrees(weather.temperature), left + iconSize * 1.18f, centerY + unit * 0.085f, unit * 0.26f, thin)
    }

    private fun drawDetails(canvas: Canvas, weather: Weather, x: Float, y: Float, unit: Float, align: Paint.Align) {
        write(canvas, weather.place, x, y, unit * 0.062f, light, align = align)
        write(canvas, weather.description, x, y + unit * 0.08f, unit * 0.05f, light, ACCENT, align)
        val details = "Ressenti ${degrees(weather.feelsLike)}  ·  Vent ${weather.wind} km/h  ·  Humidité ${weather.humidity} %"
        write(canvas, details, x, y + unit * 0.15f, unit * 0.032f, light, FAINT, align)
    }

    private fun drawHours(canvas: Canvas, hours: List<HourForecast>, y: Float, height: Float) =
        columns(hours.size) { i, x, columnWidth ->
            val hour = hours[i]
            val label = if (i == 0) "Maint." else "${hour.hour} h"
            write(canvas, label, x, y - height * 0.36f, height * 0.13f, light, FAINT, Paint.Align.CENTER)
            icon.draw(canvas, hour.sky, hour.isDay, x, y - height * 0.03f, minOf(columnWidth * 0.62f, height * 0.44f))
            write(canvas, degrees(hour.temperature), x, y + height * 0.4f, height * 0.17f, light, align = Paint.Align.CENTER)
        }

    private fun drawDay(canvas: Canvas, day: DayForecast, isToday: Boolean, x: Float, y: Float, width: Float, height: Float) {
        val label = if (isToday) "Auj." else nameOf(day, shortDay)
        write(canvas, label, x, y - height * 0.36f, height * 0.13f, light, FAINT, Paint.Align.CENTER)
        icon.draw(canvas, day.sky, isDay = true, x, y - height * 0.06f, minOf(width * 0.6f, height * 0.4f))
        write(canvas, degrees(day.high), x, y + height * 0.31f, height * 0.17f, light, align = Paint.Align.CENTER)
        write(canvas, degrees(day.low), x, y + height * 0.47f, height * 0.12f, light, FAINT, Paint.Align.CENTER)
    }

    private fun drawDayLine(canvas: Canvas, day: DayForecast, isToday: Boolean, y: Float, height: Float) {
        val margin = width * MARGIN
        val size = minOf(height * 0.42f, width * 0.058f)
        val baseline = y + size * 0.35f
        val right = width - margin
        write(canvas, if (isToday) "Aujourd'hui" else nameOf(day, fullDay), margin, baseline, size, light)
        icon.draw(canvas, day.sky, isDay = true, width * 0.56f, y, minOf(height * 0.8f, width * 0.13f))
        write(canvas, degrees(day.high), right - size * 2.6f, baseline, size, light, align = Paint.Align.RIGHT)
        write(canvas, degrees(day.low), right, baseline, size, light, FAINT, Paint.Align.RIGHT)
    }

    private fun nameOf(day: DayForecast, format: SimpleDateFormat) =
        format.format(dayDate.parse(day.date)!!).trimEnd('.').replaceFirstChar { it.uppercase() }

    private inline fun columns(count: Int, draw: (index: Int, x: Float, width: Float) -> Unit) {
        val margin = minOf(width, height) * MARGIN
        val columnWidth = (width - 2 * margin) / count.coerceAtLeast(1)
        for (i in 0 until count) draw(i, margin + columnWidth * (i + 0.5f), columnWidth)
    }

    private fun write(
        canvas: Canvas, value: String, x: Float, y: Float, size: Float, face: Typeface,
        color: Int = Color.WHITE, align: Paint.Align = Paint.Align.LEFT,
    ) {
        text.typeface = face
        text.textSize = size
        text.color = color
        text.textAlign = align
        canvas.drawText(value, x, y, text)
    }

    private companion object {
        const val MARGIN = 0.075f
        const val MAX_DAYS = 6
        val ACCENT = Color.rgb(0xFF, 0xB4, 0x54)
        val FAINT = Color.argb(150, 255, 255, 255)
    }
}
