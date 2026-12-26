package io.github.mak45.cadre.weather

import io.github.mak45.cadre.config.Place
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.roundToInt

enum class Sky { CLEAR, PARTLY_CLOUDY, CLOUDY, FOG, DRIZZLE, RAIN, SNOW, STORM }

class HourForecast(val hour: Int, val temperature: Int, val sky: Sky, val isDay: Boolean, val rainChance: Int)

/** [date] au format « AAAA-MM-JJ ». */
class DayForecast(val date: String, val low: Int, val high: Int, val sky: Sky, val rainChance: Int)

class Weather(
    val place: String,
    val fetchedAt: Long,
    val temperature: Int,
    val feelsLike: Int,
    val humidity: Int,
    val wind: Int,
    val sky: Sky,
    val description: String,
    val isDay: Boolean,
    val hours: List<HourForecast>,
    val days: List<DayForecast>,
)

/** « −3° », avec un vrai signe moins : le trait d'union est trop court pour se lire de loin. */
fun degrees(temperature: Int): String = if (temperature < 0) "−${-temperature}°" else "$temperature°"

/** Adresses et réponses d'Open-Meteo (gratuit, sans clé ni compte). */
object OpenMeteo {
    fun forecastUrl(place: Place): String = String.format(
        Locale.US,
        "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,is_day,weather_code,wind_speed_10m" +
            "&hourly=temperature_2m,weather_code,is_day,precipitation_probability" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
            "&timezone=auto&forecast_days=6",
        place.latitude, place.longitude,
    )

    fun searchUrl(query: String): String =
        "https://geocoding-api.open-meteo.com/v1/search?count=8&language=fr&format=json&name=" +
            URLEncoder.encode(query, "UTF-8")

    /** @throws JSONException si la réponse n'a pas la forme attendue. */
    fun parseForecast(place: String, json: JSONObject, fetchedAt: Long): Weather {
        val current = json.getJSONObject("current")
        val code = current.getInt("weather_code")
        val hourly = json.getJSONObject("hourly")
        val daily = json.getJSONObject("daily")
        return Weather(
            place = place,
            fetchedAt = fetchedAt,
            temperature = current.getDouble("temperature_2m").roundToInt(),
            feelsLike = current.getDouble("apparent_temperature").roundToInt(),
            humidity = current.getDouble("relative_humidity_2m").roundToInt(),
            wind = current.getDouble("wind_speed_10m").roundToInt(),
            sky = sky(code),
            description = describe(code),
            isDay = current.getInt("is_day") == 1,
            hours = parseHours(hourly, current.getString("time")),
            days = parseDays(daily),
        )
    }

    fun parsePlaces(json: JSONObject): JSONArray {
        val results = json.optJSONArray("results") ?: JSONArray()
        val places = JSONArray()
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            val details = listOf(item.optString("admin1"), item.optString("country")).filter { it.isNotEmpty() }
            places.put(
                JSONObject()
                    .put("name", item.optString("name"))
                    .put("details", details.joinToString(", "))
                    .put("latitude", item.optDouble("latitude", 0.0))
                    .put("longitude", item.optDouble("longitude", 0.0)),
            )
        }
        return places
    }

    /** Les 24 prochaines heures à partir de l'heure en cours ([now] : « 2026-12-25T18:45 », heure locale du lieu). */
    private fun parseHours(hourly: JSONObject, now: String): List<HourForecast> {
        val times = hourly.getJSONArray("time")
        val currentHour = now.substringBefore(':')
        val first = (0 until times.length()).firstOrNull { times.getString(it).substringBefore(':') >= currentHour } ?: 0
        return (first until minOf(first + 24, times.length())).map { i ->
            HourForecast(
                hour = times.getString(i).substringAfter('T').substringBefore(':').toInt(),
                temperature = hourly.getJSONArray("temperature_2m").getDouble(i).roundToInt(),
                sky = sky(hourly.getJSONArray("weather_code").getInt(i)),
                isDay = hourly.getJSONArray("is_day").getInt(i) == 1,
                rainChance = hourly.getJSONArray("precipitation_probability").optInt(i, 0),
            )
        }
    }

    private fun parseDays(daily: JSONObject): List<DayForecast> {
        val dates = daily.getJSONArray("time")
        return (0 until dates.length()).map { i ->
            DayForecast(
                date = dates.getString(i),
                low = daily.getJSONArray("temperature_2m_min").getDouble(i).roundToInt(),
                high = daily.getJSONArray("temperature_2m_max").getDouble(i).roundToInt(),
                sky = sky(daily.getJSONArray("weather_code").getInt(i)),
                rainChance = daily.getJSONArray("precipitation_probability_max").optInt(i, 0),
            )
        }
    }

    /** Codes météo de l'OMM, tels que documentés par Open-Meteo. */
    private fun sky(code: Int): Sky = when (code) {
        0 -> Sky.CLEAR
        1, 2 -> Sky.PARTLY_CLOUDY
        45, 48 -> Sky.FOG
        in 51..57 -> Sky.DRIZZLE
        in 61..67, in 80..82 -> Sky.RAIN
        in 71..77, 85, 86 -> Sky.SNOW
        in 95..99 -> Sky.STORM
        else -> Sky.CLOUDY
    }

    private fun describe(code: Int): String = when (code) {
        0 -> "Ciel dégagé"
        1 -> "Plutôt dégagé"
        2 -> "Partiellement nuageux"
        3 -> "Couvert"
        45 -> "Brouillard"
        48 -> "Brouillard givrant"
        51, 53, 55 -> "Bruine"
        56, 57 -> "Bruine verglaçante"
        61 -> "Pluie faible"
        63 -> "Pluie"
        65 -> "Forte pluie"
        66, 67 -> "Pluie verglaçante"
        71 -> "Neige faible"
        73 -> "Neige"
        75 -> "Fortes chutes de neige"
        77 -> "Neige en grains"
        80 -> "Averses faibles"
        81 -> "Averses"
        82 -> "Fortes averses"
        85, 86 -> "Averses de neige"
        95 -> "Orage"
        96, 99 -> "Orage et grêle"
        else -> "Nuageux"
    }
}
