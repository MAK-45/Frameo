package io.github.mak45.cadre.system

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.view.WindowManager

/**
 * Allumage et extinction de l'écran sans root.
 *
 * Une appli normale ne peut pas éteindre l'écran. On cesse donc de le garder allumé, et Android l'éteint tout seul
 * après son délai de veille (réglé à 1 minute par `tools/cadre.mjs installer`).
 */
object ScreenPower {
    @Suppress("DEPRECATION")
    fun showOverLockScreen(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            activity.setShowWhenLocked(true)
            activity.setTurnScreenOn(true)
        } else {
            activity.window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }
    }

    /** [brightness] entre 0 et 1. Ne concerne que notre fenêtre : aucun réglage du système n'est modifié. */
    fun apply(activity: Activity, keepOn: Boolean, brightness: Float) {
        val window = activity.window
        if (keepOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        if (window.attributes.screenBrightness != brightness) {
            window.attributes = window.attributes.apply { screenBrightness = brightness }
        }
    }

    /** Allume l'écran, et l'empêche de s'éteindre pendant [forMs]. */
    @Suppress("DEPRECATION") // seul moyen de rallumer l'écran depuis l'arrière-plan
    @SuppressLint("WakelockTimeout")
    fun turnOn(context: Context, forMs: Long = 3_000) {
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        power.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "cadre:reveil",
        ).acquire(forMs)
    }

    /** Programme le rallumage à [time], même si le cadre s'est mis en veille profonde. */
    @SuppressLint("MissingPermission") // l'autorisation d'alarme exacte ne concerne que les applis visant Android 12+
    fun wakeAt(context: Context, time: Long) {
        val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = PendingIntent.getBroadcast(
            context, 0, Intent(context, WakeReceiver::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, intent)
    }
}

class WakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = ScreenPower.turnOn(context)
}
