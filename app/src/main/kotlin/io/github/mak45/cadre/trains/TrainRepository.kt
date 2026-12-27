package io.github.mak45.cadre.trains

import android.os.SystemClock
import io.github.mak45.cadre.CadreApp
import io.github.mak45.cadre.net.readJson
import org.json.JSONException
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException

/** Ce qu'un écran veut suivre : un trajet, et la clé qui donne accès à ses horaires. */
data class Trip(val key: String, val from: String, val to: String)

/**
 * Demande les horaires à Île-de-France Mobilités, seulement tant qu'un écran les montre : une clé n'a droit qu'à un certain
 * nombre de demandes par jour. Tout se passe sur le thread principal, sauf la demande elle-même.
 */
class TrainRepository(private val app: CadreApp) {
    /** Ce que donne une demande : soit [trouble], soit les horaires, avec ce qu'il reste de demandes et pour combien de temps. */
    private class Answer(
        val trouble: Trouble?, val timetables: Map<Trip, Timetable> = emptyMap(),
        val receivedAt: Long = 0, val left: Int? = null, val seconds: Int? = null,
    )

    internal var url = IdfMobilites.URL // remplacée par les tests

    private val refresh = Runnable { fetch() }
    private var trip: Trip? = null
    private var stay: Long? = null
    private var listener: (() -> Unit)? = null
    private var asking = false
    private var failures = 0

    /** Quand la prochaine demande sera permise, selon [SystemClock.elapsedRealtime]. */
    private var nextRequest = 0L

    /** Écart entre l'heure d'Île-de-France Mobilités et [SystemClock.elapsedRealtime]. */
    private var clock: Long? = null

    /**
     * Derniers horaires de chaque trajet déjà montré. Une réponse décrit toute la ligne, elle les met donc tous à jour : un
     * écran pour l'aller et un pour le retour ne demandent pas plus qu'un seul.
     */
    private val timetables = HashMap<Trip, Timetable>()

    /** Derniers horaires reçus pour le trajet suivi. Gardés quand l'écran s'en va : il les retrouve en revenant. */
    val timetable: Timetable? get() = timetables[trip]

    /** Pourquoi la dernière demande a échoué, ou null si elle a réussi. */
    var trouble: Trouble? = null
        private set

    /** L'heure des gares. Avec celle du cadre, une horloge en retard de trois minutes ferait rater le train. */
    val now: Long get() = clock?.let { SystemClock.elapsedRealtime() + it } ?: System.currentTimeMillis()

    /**
     * Suit [wanted] jusqu'à [unwatch], prévu dans [stay] millisecondes si l'écran n'est que de passage. [listener] est prévenu
     * sur le thread principal après chaque demande, réussie ou non.
     */
    fun watch(wanted: Trip, stay: Long?, listener: () -> Unit) {
        if (wanted.key != trip?.key) trouble = null // un refus ne concernait que l'ancienne
        trip = wanted
        this.stay = stay
        // Jamais reçus, ou en panne la dernière fois : on demande tout de suite. Après un refus, revenir n'y change rien.
        if (trouble?.isRefusal != true && (timetable == null || trouble != null)) {
            failures = 0
            nextRequest = 0
        }
        this.listener = listener
        schedule()
    }

    fun unwatch() {
        listener = null
        app.main.removeCallbacks(refresh)
    }

    private fun schedule() {
        app.main.removeCallbacks(refresh)
        if (!asking) app.main.postDelayed(refresh, (nextRequest - SystemClock.elapsedRealtime()).coerceAtLeast(0))
    }

    private fun fetch() {
        val wanted = trip ?: return
        val trips = timetables.keys.filter { it.key == wanted.key }.toSet() + wanted
        asking = true
        app.network.execute {
            val answer = ask(wanted.key, trips)
            app.main.post { onAnswer(trips, answer) }
        }
    }

    private fun onAnswer(trips: Set<Trip>, answer: Answer) {
        asking = false
        val expected = trip in trips // faux si le trajet ou la clé ont changé pendant la demande
        if (expected) remember(answer)
        val listener = listener ?: return
        schedule()
        if (expected) listener()
    }

    private fun remember(answer: Answer) {
        val time = SystemClock.elapsedRealtime()
        trouble = answer.trouble
        if (answer.trouble == null) {
            timetables += answer.timetables
            clock = answer.timetables.values.first().fetchedAt - answer.receivedAt
            failures = 0
        } else {
            failures++
        }
        nextRequest = time +
            (answer.trouble?.let { Pace.afterFailure(it, failures) } ?: Pace.afterAnswer(answer.left, answer.seconds, stay))
    }

    private fun ask(key: String, trips: Set<Trip>): Answer {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        connection.setRequestProperty("apikey", key)
        connection.setRequestProperty("Accept", "application/json")
        return try {
            val status = connection.responseCode
            val receivedAt = SystemClock.elapsedRealtime() // avant de lire la suite, qui peut prendre plusieurs secondes
            if (status != 200) return Answer(IdfMobilites.trouble(status, connection.contentType))
            val json = connection.readJson(MAX_BYTES)
            Answer(
                null, trips.associateWith { IdfMobilites.parse(json, it.from, it.to) }, receivedAt,
                connection.getHeaderField("Ratelimit-Remaining")?.toIntOrNull(),
                connection.getHeaderField("Ratelimit-Reset")?.toIntOrNull(),
            )
        } catch (_: JSONException) {
            Answer(Trouble.SERVICE)
        } catch (error: IOException) {
            Answer(if (error is UnknownHostException || error is ConnectException) Trouble.OFFLINE else Trouble.SERVICE)
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val TIMEOUT_MS = 15_000

        /** Tous les trains de la ligne, avec tous leurs arrêts : environ 400 Ko un samedi, davantage aux heures de pointe. */
        const val MAX_BYTES = 3 * 1024 * 1024
    }
}
