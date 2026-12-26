package io.github.mak45.cadre.remote

import java.security.MessageDigest

/**
 * Vérifie le code de la télécommande et ralentit les essais au hasard.
 *
 * Après [FREE_TRIES] erreurs, tout nouvel essai est bloqué 30 s, puis 60 s, 120 s… jusqu'à une heure.
 */
class PinGuard(private val clock: () -> Long) {
    private var failures = 0
    private var blockedUntil = 0L

    enum class Verdict { ACCEPTED, REFUSED, BLOCKED }

    @Synchronized
    fun check(expected: String, given: String?): Verdict {
        val now = clock()
        if (now < blockedUntil) return Verdict.BLOCKED
        if (given != null && MessageDigest.isEqual(expected.toByteArray(), given.toByteArray())) {
            failures = 0
            return Verdict.ACCEPTED
        }
        // Une page ouverte sans code n'est pas une tentative.
        if (given.isNullOrEmpty()) return Verdict.REFUSED
        failures++
        if (failures >= FREE_TRIES) {
            val step = (failures - FREE_TRIES).coerceAtMost(7)
            blockedUntil = now + minOf(BASE_BLOCK_MS shl step, MAX_BLOCK_MS)
        }
        return Verdict.REFUSED
    }

    private companion object {
        const val FREE_TRIES = 5
        const val BASE_BLOCK_MS = 30_000L
        const val MAX_BLOCK_MS = 3_600_000L
    }
}
