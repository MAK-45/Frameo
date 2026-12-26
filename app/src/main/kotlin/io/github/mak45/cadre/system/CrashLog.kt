package io.github.mak45.cadre.system

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Garde la dernière erreur fatale, pour la relire depuis le téléphone sans câble ni ADB. */
object CrashLog {
    private const val MAX_LENGTH = 6000

    fun install(context: Context) {
        val file = file(context)
        val next = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val date = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date())
                file.writeText("$date · ${thread.name}\n${error.stackTraceToString().take(MAX_LENGTH)}")
            } catch (_: Exception) {
                // Disque plein : on laisse quand même Android traiter l'erreur d'origine.
            }
            next?.uncaughtException(thread, error)
        }
    }

    fun read(context: Context): String = file(context).let { if (it.exists()) it.readText() else "" }

    private fun file(context: Context) = File(context.filesDir, "derniere-erreur.txt")
}
