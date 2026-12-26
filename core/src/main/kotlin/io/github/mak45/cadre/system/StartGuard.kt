package io.github.mak45.cadre.system

import java.io.File

/**
 * Détecte les redémarrages en boucle.
 *
 * L'appli est l'écran d'accueil du cadre : si une page web ou une image la fait planter, Android la relance
 * aussitôt, et elle replante. Au bout de [LIMIT] démarrages en [WINDOW_MS], on passe en mode sans échec.
 * On compte les démarrages plutôt que les erreurs pour couvrir aussi les plantages natifs et le manque de mémoire.
 */
class StartGuard(private val file: File) {

    /** Enregistre un démarrage. Renvoie vrai s'il faut démarrer en mode sans échec. */
    fun registerStart(now: Long): Boolean {
        val recent = read().filter { it in (now - WINDOW_MS)..now } + now
        write(recent.takeLast(LIMIT))
        return recent.size >= LIMIT
    }

    /** L'appli tourne depuis assez longtemps, ou l'utilisateur a repris la main. */
    fun clear() {
        file.delete()
    }

    private fun read(): List<Long> =
        if (file.exists()) file.readText().lines().mapNotNull { it.toLongOrNull() } else emptyList()

    private fun write(starts: List<Long>) = file.writeText(starts.joinToString("\n"))

    companion object {
        const val LIMIT = 4
        const val WINDOW_MS = 3 * 60_000L
    }
}
