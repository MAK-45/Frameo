package io.github.mak45.cadre.weather

import io.github.mak45.cadre.CadreApp
import io.github.mak45.cadre.config.Place
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList

/** Va chercher la météo toutes les demi-heures et garde la dernière réponse sur le disque. */
class WeatherRepository(private val app: CadreApp) {
    private val file = File(app.filesDir, "meteo.json")
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val refresh = Runnable { fetch() }

    @Volatile
    private var place = Place.NONE
    private var failures = 0

    @Volatile
    internal var latest: Weather? = null // modifié directement par les tests

    /** Dernière météo connue, ou null s'il n'y en a pas ou si elle est trop vieille pour être utile. */
    val current: Weather? get() = latest?.takeIf { System.currentTimeMillis() - it.fetchedAt in 0..MAX_AGE_MS }

    fun start() {
        place = app.store.current["weather"].place("place")
        app.network.execute { restore() }
        fetch()
        app.store.addListener { config ->
            app.main.post {
                val wanted = config["weather"].place("place")
                if (wanted != place) {
                    place = wanted
                    latest = null
                    failures = 0
                    changed()
                    fetch()
                }
            }
        }
    }

    /** Prévenu sur le thread principal quand la météo change. */
    fun addListener(listener: () -> Unit) {
        listeners += listener
    }

    fun removeListener(listener: () -> Unit) {
        listeners -= listener
    }

    /** Villes correspondant à [query]. @throws IOException sans accès à Internet. */
    fun search(query: String): JSONArray =
        if (query.isBlank()) JSONArray() else OpenMeteo.parsePlaces(download(OpenMeteo.searchUrl(query.trim())))

    private fun fetch() {
        app.main.removeCallbacks(refresh)
        val wanted = place
        if (!wanted.isSet) return
        app.network.execute {
            val weather = try {
                val json = download(OpenMeteo.forecastUrl(wanted))
                val now = System.currentTimeMillis()
                OpenMeteo.parseForecast(wanted.name, json, now).also {
                    save(json.put("lu", now).put("lieu", wanted.toJson()))
                }
            } catch (_: IOException) {
                null
            } catch (_: JSONException) {
                null
            }
            app.main.post { onFetched(wanted, weather) }
        }
    }

    private fun onFetched(wanted: Place, weather: Weather?) {
        if (wanted != place) return // la ville a changé pendant la requête
        if (weather != null) {
            latest = weather
            failures = 0
            changed()
        } else {
            failures++
        }
        val delay = if (failures == 0) REFRESH_MS else minOf(RETRY_MS shl (failures - 1).coerceAtMost(4), REFRESH_MS)
        app.main.removeCallbacks(refresh)
        app.main.postDelayed(refresh, delay)
    }

    /** Pour retrouver la météo dès le prochain démarrage. Sans gravité si la mémoire interne est pleine. */
    private fun save(json: JSONObject) = try {
        file.writeText(json.toString())
    } catch (_: IOException) {
        file.delete()
    }

    private fun restore() {
        try {
            if (!file.exists()) return
            val json = JSONObject(file.readText())
            val saved = json.getJSONObject("lieu")
            if (saved.toString() != place.toJson().toString()) return
            val weather = OpenMeteo.parseForecast(place.name, json, json.getLong("lu"))
            app.main.post {
                if (latest == null) {
                    latest = weather
                    changed()
                }
            }
        } catch (_: JSONException) {
            file.delete()
        } catch (_: IOException) {
            // Illisible : elle sera bientôt retéléchargée.
        }
    }

    private fun changed() = listeners.forEach { it() }

    /** Télécharge un petit fichier JSON. Toute erreur, y compris de format, devient une [IOException]. */
    private fun download(url: String): JSONObject {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        try {
            if (connection.responseCode != 200) throw IOException("Réponse ${connection.responseCode}")
            val body = ByteArrayOutputStream()
            val chunk = ByteArray(8 * 1024)
            connection.inputStream.use {
                while (true) {
                    val n = it.read(chunk)
                    if (n < 0) break
                    body.write(chunk, 0, n)
                    if (body.size() > MAX_BYTES) throw IOException("Réponse trop longue")
                }
            }
            return JSONObject(body.toString("UTF-8"))
        } catch (error: JSONException) {
            throw IOException(error)
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val REFRESH_MS = 30 * 60_000L
        const val RETRY_MS = 60_000L
        const val MAX_AGE_MS = 6 * 3_600_000L
        const val TIMEOUT_MS = 15_000
        const val MAX_BYTES = 512 * 1024
    }
}
