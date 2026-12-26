package io.github.mak45.cadre.trains

import java.util.Calendar
import java.util.TimeZone

private const val MINUTE = 60_000L

/** Un train qui va d'une gare à une autre. Les instants sont en millisecondes depuis 1970. */
class Train(
    /** Son nom sur le quai : « PUCA ». */
    val mission: String,
    /** Voie de départ, vide tant qu'elle n'est pas connue. */
    val platform: String,
    /** Départ inscrit à l'horaire. */
    val planned: Long,
    /** Départ attendu, retard compris. */
    val expected: Long,
    /** Arrivée attendue, ou null si elle n'est pas annoncée. */
    val arrival: Long?,
    /** Gares où il s'arrête entre le départ et l'arrivée. */
    val stops: List<String>,
    private val announcedLate: Boolean = false,
    val isCancelled: Boolean = false,
    val isAtPlatform: Boolean = false,
) {
    val isDirect: Boolean get() = stops.isEmpty()

    /** Minutes de retard entières. */
    val delay: Int get() = ((expected - planned) / MINUTE).toInt().coerceAtLeast(0)

    /** Vrai aussi pour un retard annoncé sans dire de combien. */
    val isLate: Boolean get() = announcedLate || delay > 0

    /** Durée du trajet en minutes, égale à l'écart entre les deux heures affichées. */
    val duration: Int? get() = arrival?.let { (it / MINUTE - expected / MINUTE).toInt() }

    /** Minutes avant le départ, arrondies vers le bas : mieux vaut attendre un peu que rater le train. */
    fun minutesLeft(now: Long): Int = ((expected - now) / MINUTE).toInt().coerceAtLeast(0)
}

/** Les trains d'un trajet, tels qu'ils étaient annoncés à [fetchedAt]. */
class Timetable(val fetchedAt: Long, trains: List<Train>) {
    private val trains = trains.filter { it.planned <= fetchedAt + HORIZON }.sortedBy { it.expected }

    /** Les trains qui ne sont pas encore partis, supprimés compris, du plus proche au plus lointain. */
    fun upcoming(now: Long): List<Train> = trains.filter { it.expected >= now }

    /** Le premier train à prendre. */
    fun next(now: Long): Train? = trains.firstOrNull { it.expected >= now && !it.isCancelled }

    /** Prochain instant où l'affichage change : une minute de moins avant un train, un départ, ou l'heure qu'il est. */
    fun nextChange(now: Long): Long {
        val clock = now - now % MINUTE + MINUTE
        return minOf(clock, trains.filter { it.expected >= now }.minOfOrNull { it.expected - it.minutesLeft(now) * MINUTE + 1 } ?: clock)
    }

    private companion object {
        /**
         * Un train n'est annoncé qu'une heure avant de quitter sa toute première gare. Au-delà, la liste aurait des trous : un
         * direct venu de loin y serait déjà, mais pas l'omnibus qui passe avant lui.
         */
        const val HORIZON = 60 * MINUTE
    }
}

/** « 14:53 ». Toujours l'heure de Paris, celle des gares, même si le cadre est réglé sur un autre fuseau. */
fun parisTime(instant: Long): String {
    val time = Calendar.getInstance(TimeZone.getTimeZone("Europe/Paris")).apply { timeInMillis = instant }
    val minute = time.get(Calendar.MINUTE).toString().padStart(2, '0')
    return "${time.get(Calendar.HOUR_OF_DAY).toString().padStart(2, '0')}:$minute"
}

/** Un nom de gare sur deux lignes à peu près égales : « Asnières- / sur-Seine ». Une seule ligne s'il n'a qu'un mot. */
fun splitName(name: String): List<String> {
    val cut = name.indices.drop(1).filter { name[it - 1] == '-' && name[it] != ' ' || name[it] == ' ' }
        .minByOrNull { maxOf(it, name.length - it) } ?: return listOf(name)
    return listOf(name.substring(0, cut).trim(), name.substring(cut).trim())
}
