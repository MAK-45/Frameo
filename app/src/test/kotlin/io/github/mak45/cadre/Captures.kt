package io.github.mak45.cadre

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.View.MeasureSpec
import io.github.mak45.cadre.weather.DayForecast
import io.github.mak45.cadre.weather.HourForecast
import io.github.mak45.cadre.weather.Sky
import io.github.mak45.cadre.weather.Weather
import java.io.File

/** Captures d'écran produites par les tests, à regarder dans `app/build/captures/`. */
internal object Captures {
    private val folder = File("build/captures").apply { mkdirs() }

    fun save(name: String, width: Int = 1280, height: Int = 800, draw: (Canvas) -> Unit) {
        val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        draw(Canvas(image))
        File(folder, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        image.recycle()
    }

    /** Mesure [view] comme si elle remplissait l'écran du cadre, puis la dessine. */
    fun save(name: String, view: View, width: Int = 1280, height: Int = 800) {
        view.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        view.layout(0, 0, width, height)
        save(name, width, height, view::draw)
    }
}

internal fun sampleWeather(fetchedAt: Long = System.currentTimeMillis()): Weather {
    val hours = listOf(Sky.PARTLY_CLOUDY, Sky.PARTLY_CLOUDY, Sky.CLOUDY, Sky.SNOW, Sky.SNOW, Sky.CLOUDY, Sky.FOG, Sky.CLEAR)
    val days = listOf(Sky.PARTLY_CLOUDY, Sky.SNOW, Sky.CLOUDY, Sky.CLEAR, Sky.RAIN, Sky.STORM)
    return Weather(
        place = "Saint-Étienne", fetchedAt = fetchedAt, temperature = -3, feelsLike = -7, humidity = 81, wind = 14,
        sky = Sky.PARTLY_CLOUDY, description = "Partiellement nuageux", isDay = true,
        hours = List(24) { HourForecast((15 + it) % 24, -3 - it / 3, hours[it % hours.size], it in 0..2 || it > 17, 10) },
        days = List(6) { DayForecast("2026-12-${25 + it}", -7 + it, -2 + it * 2, days[it], 20) },
    )
}
