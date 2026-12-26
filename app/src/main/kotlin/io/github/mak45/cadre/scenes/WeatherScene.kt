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
import java.text.SimpleDateFormat
import java.util.Locale

val WeatherType = ScreenType(
    id = "weather",
    label = "Météo",
    about = "Temps actuel, prochaines heures et prochains jours.",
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
    private val dayName = SimpleDateFormat("EEE", Locale.FRANCE)
    private val dayDate = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        background.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(), Color.rgb(0x14, 0x1E, 0x30), Color.rgb(0x0A, 0x0E, 0x16), Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), background)
        val weather = weather ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        val unit = minOf(w, h)
        val margin = unit * 0.075f
        val portrait = h > w

        drawNow(canvas, weather, w, margin, unit)
        val nowBottom = margin + unit * 0.36f
        val rowHeight = (h - nowBottom - margin * 0.6f) / if (showHours) 2 else 1
        if (showHours) {
            val count = if (portrait) 6 else 8
            val step = if (portrait) 2 else 1
            val hours = weather.hours.filterIndexed { i, _ -> i % step == 0 }.take(count)
            columns(hours.size, w, margin) { i, x, columnWidth ->
                drawHour(canvas, hours[i], i == 0, x, nowBottom + rowHeight / 2, columnWidth, rowHeight * 0.78f)
            }
        }
        val days = weather.days.take(6)
        val daysY = nowBottom + rowHeight * if (showHours) 1.5f else 0.5f
        columns(days.size, w, margin) { i, x, columnWidth ->
            drawDay(canvas, days[i], i == 0, x, daysY, columnWidth, rowHeight * 0.84f)
        }
    }

    private fun drawNow(canvas: Canvas, weather: Weather, w: Float, margin: Float, unit: Float) {
        val iconSize = unit * 0.3f
        val centerY = margin + unit * 0.15f
        icon.draw(canvas, weather.sky, weather.isDay, margin + iconSize / 2, centerY, iconSize)

        write(canvas, "${weather.temperature}°", margin + iconSize * 1.18f, centerY + unit * 0.085f, unit * 0.26f, thin)
        val right = w - margin
        write(canvas, weather.place, right, centerY - unit * 0.075f, unit * 0.062f, light, align = Paint.Align.RIGHT)
        write(canvas, weather.description, right, centerY + unit * 0.005f, unit * 0.05f, light, ACCENT, Paint.Align.RIGHT)
        write(
            canvas, "Ressenti ${weather.feelsLike}°  ·  Vent ${weather.wind} km/h  ·  Humidité ${weather.humidity} %",
            right, centerY + unit * 0.075f, unit * 0.032f, light, FAINT, Paint.Align.RIGHT,
        )
    }

    private fun drawHour(canvas: Canvas, hour: HourForecast, isNow: Boolean, x: Float, y: Float, width: Float, height: Float) {
        val size = minOf(width * 0.62f, height * 0.44f)
        val label = if (isNow) "Maint." else "${hour.hour} h"
        write(canvas, label, x, y - height * 0.36f, height * 0.13f, light, FAINT, Paint.Align.CENTER)
        icon.draw(canvas, hour.sky, hour.isDay, x, y - height * 0.03f, size)
        write(canvas, "${hour.temperature}°", x, y + height * 0.4f, height * 0.17f, light, align = Paint.Align.CENTER)
    }

    private fun drawDay(canvas: Canvas, day: DayForecast, isToday: Boolean, x: Float, y: Float, width: Float, height: Float) {
        val size = minOf(width * 0.6f, height * 0.4f)
        val label = if (isToday) "Auj." else dayName.format(dayDate.parse(day.date)!!).trimEnd('.').replaceFirstChar { it.uppercase() }
        write(canvas, label, x, y - height * 0.36f, height * 0.13f, light, FAINT, Paint.Align.CENTER)
        icon.draw(canvas, day.sky, isDay = true, x, y - height * 0.06f, size)
        write(canvas, "${day.high}°", x, y + height * 0.31f, height * 0.17f, light, align = Paint.Align.CENTER)
        write(canvas, "${day.low}°", x, y + height * 0.47f, height * 0.12f, light, FAINT, Paint.Align.CENTER)
    }

    private inline fun columns(count: Int, w: Float, margin: Float, draw: (index: Int, x: Float, width: Float) -> Unit) {
        val columnWidth = (w - 2 * margin) / count.coerceAtLeast(1)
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
        val ACCENT = Color.rgb(0xFF, 0xB4, 0x54)
        val FAINT = Color.argb(150, 255, 255, 255)
    }
}
