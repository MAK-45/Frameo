package io.github.mak45.cadre.engine

import io.github.mak45.cadre.config.Config
import io.github.mak45.cadre.config.Screen

/**
 * Décide quel écran montrer.
 *
 * [canShow] dit si un écran a de quoi s'afficher (carte SD présente, ville choisie…). Un écran sans
 * contenu est sauté dans le défilement, mais reste visible si on l'a épinglé : il explique alors ce qui manque.
 */
class Playlist(private val canShow: (Screen) -> Boolean) {

    /** L'écran à montrer maintenant : celui en cours s'il convient encore, sinon le meilleur remplaçant. */
    fun choose(config: Config, currentId: String?): Screen? {
        config.screen(config.pinned)?.let { return it }
        // L'écran s'allume : un cadre photo commence par les photos, où qu'elles soient dans la liste.
        if (currentId == null) config.screens.firstOrNull { it.kind.id == PHOTOS && isCandidate(it) }?.let { return it }
        val current = currentId?.let(config::screen)
        return if (current != null && isCandidate(current)) current else step(config, currentId, 1)
    }

    /** L'écran suivant ([direction] = 1) ou précédent (-1) du défilement. */
    fun step(config: Config, currentId: String?, direction: Int): Screen? {
        val screens = config.screens
        if (screens.isEmpty()) return null
        val start = screens.indexOfFirst { it.id == currentId }
        val first = if (start < 0 && direction > 0) -1 else maxOf(start, 0)
        for (offset in 1..screens.size) {
            val candidate = screens[Math.floorMod(first + direction * offset, screens.size)]
            if (isCandidate(candidate)) return candidate
        }
        return screens.firstOrNull { it.enabled } ?: screens.first()
    }

    /**
     * L'écran à épingler quand un écran de passage a fini son temps, ou "" pour reprendre le défilement : les photos, sauf s'il
     * n'y en a pas à montrer ou si on préfère retrouver ce qu'il y avait avant.
     */
    fun home(config: Config): String {
        val passing = config.screen(config.pinned)?.takeIf { it.kind.isPassing } ?: return config.pinned
        if (config.before.isEmpty() || passing.values.text("after") == "before") return config.before
        return config.screens.firstOrNull { it.kind.id == PHOTOS && canShow(it) }?.id ?: config.before
    }

    /** Vrai s'il y a au moins deux écrans à faire défiler. */
    fun rotates(config: Config): Boolean = config.pinned.isEmpty() && config.screens.count(::isCandidate) > 1

    private fun isCandidate(screen: Screen) = screen.enabled && canShow(screen)

    private companion object {
        const val PHOTOS = "photos"
    }
}
