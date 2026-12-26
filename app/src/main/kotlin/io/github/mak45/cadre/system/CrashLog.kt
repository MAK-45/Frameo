package io.github.mak45.cadre.system

import android.content.Context
import android.os.Build
import android.os.Process
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Garde la dernière erreur fatale, pour la relire depuis le téléphone sans câble ni ADB, puis relance l'appli. */
object CrashLog {
    private const val MAX_LENGTH = 6000

    /**
     * Quand un écran d'accueil plante, Android oublie que c'est lui l'écran d'accueil, et redemande lequel choisir.
     * On quitte donc sans lui signaler l'erreur : il relance alors l'appli aussitôt. Quand [canRestart] est faux, on le
     * laisse faire : c'est le seul moyen de reprendre la main sur une appli qui ne démarre plus du tout.
     */
    fun install(context: Context, canRestart: () -> Boolean) {
        val file = file(context)
        val next = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val date = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date())
                file.writeText("$date · ${thread.name}\n${error.stackTraceToString().take(MAX_LENGTH)}")
            } catch (_: Exception) {
                // Disque plein : on laisse quand même Android traiter l'erreur d'origine.
            }
            if (canRestart()) {
                // À partir d'Android 8, le système a déjà écrit l'erreur dans son journal.
                if (Build.VERSION.SDK_INT < 26) Log.e("AndroidRuntime", "FATAL EXCEPTION: ${thread.name}", error)
                Process.killProcess(Process.myPid())
            } else {
                next?.uncaughtException(thread, error)
            }
        }
    }

    /** Vide s'il n'y a pas eu d'erreur, ou si l'appli a été mise à jour depuis. */
    fun read(context: Context): String {
        val updatedAt = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        return file(context).let { if (it.lastModified() > updatedAt) it.readText() else "" }
    }

    private fun file(context: Context) = File(context.filesDir, "derniere-erreur.txt")
}
