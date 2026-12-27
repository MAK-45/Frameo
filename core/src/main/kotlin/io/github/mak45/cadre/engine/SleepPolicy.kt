package io.github.mak45.cadre.engine

import io.github.mak45.cadre.config.Config
import io.github.mak45.cadre.config.Time
import java.util.Calendar
import java.util.TimeZone

/**
 * Ce que montre l'écran : tout, une horloge discrète, du noir, ou rien.
 *
 * [BLACK] n'est pas [NIGHT_OFF] : l'écran reste alimenté, au minimum de lumière, et un doigt suffit à le rallumer. Une fois
 * coupé pour de bon, un cadre peut exiger son bouton, quand il en a un.
 */
enum class ScreenMode { DAY, NIGHT_CLOCK, BLACK, NIGHT_OFF }

/**
 * Décide si l'écran est allumé. Il s'éteint à heures fixes, après un écran de passage, ou quand personne n'y touche depuis
 * un moment.
 *
 * `quiet` est le temps écoulé depuis le dernier contact. C'est une durée et non une heure : celle du cadre saute de plusieurs
 * années quand il la récupère sur Internet.
 */
class SleepPolicy(config: Config, private val zone: TimeZone) {
    private val night = config["night"]
    private val isScheduled = night.on("enabled")
    private val nightMode = when (night.text("mode")) {
        "clock" -> ScreenMode.NIGHT_CLOCK
        "deep" -> ScreenMode.NIGHT_OFF
        else -> ScreenMode.BLACK
    }
    private val idle = night.int("idle") * MINUTE
    private val stay = config.screen(config.pinned)?.stay

    /** Vrai quand l'écran de passage choisi a fini son temps. */
    fun isStayOver(quiet: Long): Boolean = stay != null && quiet >= stay

    /** [dark] : temps écoulé depuis la fin d'un écran de passage, si personne ne s'est manifesté depuis. */
    fun modeAt(now: Long, quiet: Long, dark: Long? = null): ScreenMode {
        if (stay != null && quiet < stay) return ScreenMode.DAY // même la nuit : on part peut-être avant l'aube
        if (endOfNight(now) != null) return if (quiet < AWAKE) ScreenMode.DAY else nightMode
        val lit = litFor(now)
        val isAlone = dark != null && dark < lit || idle > 0 && minOf(quiet, lit) >= idle
        return if (isAlone) ScreenMode.BLACK else ScreenMode.DAY
    }

    /**
     * Vrai si l'appli peut redémarrer sans gêner personne, pour se mettre à jour. Jamais dans le noir : elle rallume l'écran en
     * démarrant. Ni sur un écran de passage : quelqu'un le lit, et son temps repartirait de zéro.
     */
    fun canRestart(mode: ScreenMode, quiet: Long): Boolean = mode == ScreenMode.DAY && stay == null && quiet >= CALM

    /** Dans combien de temps [modeAt] pourra répondre autre chose. Null si seul un doigt peut le faire changer d'avis. */
    fun nextChange(now: Long, quiet: Long): Long? {
        val delays = nights(now).flatMapTo(ArrayList()) { listOf(it.start - now, it.end - now) }
        if (stay != null) delays += stay - quiet
        if (isScheduled) delays += AWAKE - quiet
        if (idle > 0) delays += idle - minOf(quiet, litFor(now))
        return delays.filter { it > 0 }.minOrNull()
    }

    /** Fin de l'extinction en cours, donc l'heure de rallumer l'écran. Null le reste du temps. */
    fun endOfNight(now: Long): Long? = nights(now).firstOrNull { now >= it.start && now < it.end }?.end

    /** Depuis combien de temps l'heure d'allumage est passée. Elle compte comme un contact : on veut voir quelque chose. */
    private fun litFor(now: Long): Long = nights(now).filter { it.end <= now }.minOfOrNull { now - it.end } ?: Long.MAX_VALUE

    private class Night(val start: Long, val end: Long)

    /** Les extinctions à heures fixes des jours voisins : trois, pour enjamber un week-end qui n'en a pas. */
    private fun nights(now: Long): List<Night> = if (!isScheduled) emptyList() else (-3..3).mapNotNull { days ->
        nightEndingOn(Calendar.getInstance(zone).apply { timeInMillis = now; add(Calendar.DAY_OF_MONTH, days) })
    }

    /** Une nuit appartient au jour où l'on se lève : celle de vendredi à samedi suit les heures du week-end. */
    private fun nightEndingOn(day: Calendar): Night? {
        val isWeekend = day.get(Calendar.DAY_OF_WEEK) in WEEKEND
        val suffix = if (isWeekend && night.text("weekend") == "other") "Weekend" else ""
        val from = Time.minutes(night.text("from$suffix")) ?: 0
        val to = Time.minutes(night.text("to$suffix")) ?: 0
        if (from == to) return null
        val end = timeOn(day, to)
        if (from > to) day.add(Calendar.DAY_OF_MONTH, -1)
        return Night(timeOn(day, from), end)
    }

    private fun timeOn(day: Calendar, minuteOfDay: Int): Long {
        day.set(Calendar.HOUR_OF_DAY, minuteOfDay / 60)
        day.set(Calendar.MINUTE, minuteOfDay % 60)
        day.set(Calendar.SECOND, 0)
        day.set(Calendar.MILLISECOND, 0)
        return day.timeInMillis
    }

    private companion object {
        const val MINUTE = 60_000L

        /** La nuit, le temps que l'écran reste allumé après un contact. */
        const val AWAKE = 2 * MINUTE

        /** Au bout de ce temps sans contact, on suppose qu'il n'y a plus personne devant le cadre. */
        const val CALM = 2 * MINUTE
        val WEEKEND = setOf(Calendar.SATURDAY, Calendar.SUNDAY)
    }
}
