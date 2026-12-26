package io.github.mak45.cadre.engine

import io.github.mak45.cadre.config.Time
import io.github.mak45.cadre.config.Values
import java.util.Calendar
import java.util.TimeZone

enum class ScreenMode { DAY, NIGHT_CLOCK, NIGHT_OFF }

/** Décide si l'écran doit être allumé, en horloge discrète ou éteint. [night] est le groupe « Nuit » des réglages. */
class NightPolicy(night: Values, private val zone: TimeZone) {
    private val from = Time.minutes(night.text("from")) ?: 0
    private val to = Time.minutes(night.text("to")) ?: 0
    private val active = night.on("enabled") && from != to
    private val nightMode = if (night.text("mode") == "clock") ScreenMode.NIGHT_CLOCK else ScreenMode.NIGHT_OFF

    /** [awakeUntil] : quelqu'un a touché l'écran, il reste allumé jusque-là même la nuit. */
    fun modeAt(now: Long, awakeUntil: Long): ScreenMode =
        if (active && now >= awakeUntil && isNight(now)) nightMode else ScreenMode.DAY

    /** Prochain début ou fin de nuit, ou null si le mode nuit est désactivé. */
    fun nextChange(now: Long): Long? {
        if (!active) return null
        return minOf(next(from, now), next(to, now))
    }

    /** Fin de la nuit en cours, donc l'heure de rallumer l'écran. Null en dehors de la nuit. */
    fun endOfNight(now: Long): Long? = if (active && isNight(now)) next(to, now) else null

    private fun isNight(now: Long): Boolean {
        val calendar = calendarAt(now)
        val minute = calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
        return if (from < to) minute in from until to else minute >= from || minute < to
    }

    private fun next(minuteOfDay: Int, now: Long): Long {
        val calendar = calendarAt(now)
        calendar.set(Calendar.HOUR_OF_DAY, minuteOfDay / 60)
        calendar.set(Calendar.MINUTE, minuteOfDay % 60)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        if (calendar.timeInMillis <= now) calendar.add(Calendar.DAY_OF_MONTH, 1)
        return calendar.timeInMillis
    }

    private fun calendarAt(now: Long) = Calendar.getInstance(zone).apply { timeInMillis = now }
}
