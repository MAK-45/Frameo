package io.github.mak45.cadre.clock

import android.content.Context
import android.graphics.Canvas
import android.view.View
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Lit l'heure dans un fuseau horaire. À utiliser sur un seul thread. */
class ClockReader(private val zone: TimeZone) {
    private val calendar = Calendar.getInstance(zone)
    private var day = 0
    private var date = ""

    fun read(): ClockTime {
        calendar.timeInMillis = System.currentTimeMillis()
        // Avec l'année : le cadre n'a pas de pile, et peut passer d'un coup de 1970 à aujourd'hui.
        val today = calendar.get(Calendar.YEAR) * 1000 + calendar.get(Calendar.DAY_OF_YEAR)
        if (today != day) {
            day = today
            date = ClockView.frenchDate(calendar.timeInMillis, zone)
        }
        return ClockTime(calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE), calendar.get(Calendar.SECOND), date)
    }

    /** Millisecondes avant la prochaine seconde, ou la prochaine minute. */
    fun untilNext(second: Boolean): Long {
        val period = if (second) 1_000L else 60_000L
        return period - System.currentTimeMillis() % period + 5
    }
}

/** Affiche un cadran à plat et le redessine juste quand il faut : à la seconde ou à la minute, pile. */
class ClockView(context: Context, zone: TimeZone, private val everySecond: Boolean, private val face: ClockFace) :
    View(context) {

    private val clock = ClockReader(zone)
    private var time = clock.read()
    private var running = false
    private val tick = Runnable {
        time = clock.read()
        invalidate()
        scheduleTick()
    }

    fun start() {
        running = true
        tick.run()
    }

    fun stop() {
        running = false
        removeCallbacks(tick)
    }

    private fun scheduleTick() {
        removeCallbacks(tick)
        if (running) postDelayed(tick, clock.untilNext(everySecond))
    }

    override fun onDraw(canvas: Canvas) {
        face.draw(canvas, width.toFloat(), height.toFloat(), time)
        if (face.animating) postInvalidateOnAnimation()
    }

    companion object {
        /** « Jeudi 25 décembre ». */
        fun frenchDate(now: Long, zone: TimeZone): String {
            val format = SimpleDateFormat("EEEE d MMMM", Locale.FRANCE).apply { timeZone = zone }
            return format.format(Date(now)).replaceFirstChar { it.titlecase(Locale.FRANCE) }
        }
    }
}
