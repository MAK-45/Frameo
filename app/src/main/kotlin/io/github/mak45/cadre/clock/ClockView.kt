package io.github.mak45.cadre.clock

import android.content.Context
import android.graphics.Canvas
import android.view.View
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Affiche un cadran et le redessine juste quand il faut : à la seconde ou à la minute, pile. */
class ClockView(context: Context, private val zone: TimeZone, private val everySecond: Boolean, private val face: ClockFace) :
    View(context) {

    private val calendar = Calendar.getInstance(zone)
    private var time = readTime()
    private var running = false
    private val tick = Runnable {
        time = readTime()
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
        if (!running) return
        val period = if (everySecond) 1_000L else 60_000L
        postDelayed(tick, period - System.currentTimeMillis() % period + 5)
    }

    private fun readTime(): ClockTime {
        calendar.timeInMillis = System.currentTimeMillis()
        return ClockTime(
            calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE), calendar.get(Calendar.SECOND),
            frenchDate(calendar.timeInMillis, zone),
        )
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
