package io.github.mak45.cadre.update

import org.json.JSONException
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Une version de l'appli publiée sur GitHub. [size] : la taille de son APK, en octets. [changes] : ce qu'elle apporte. */
data class Release(val code: Int, val size: Long, val changes: List<String>)

/**
 * Les versions que GitHub publie à chaque changement de la branche `main` (`.github/workflows/build.yml`).
 *
 * Leur numéro est l'heure de leur dernier commit, en dizaines de secondes depuis 1970 : une version plus récente a donc un
 * numéro plus grand, sans que personne n'ait à le changer. Il est calculé par `app/build.gradle.kts`.
 */
object Releases {
    /** Un projet dérivé de celui-ci doit mettre ici sa propre adresse, sinon ses cadres recevraient les versions de l'original. */
    const val SITE = "https://github.com/MAK-45/Frameo/releases"

    fun latestUrl(site: String) = "$site/latest/download/version.json"

    fun apkUrl(site: String, release: Release) = "$site/download/v${release.code}/cadre.apk"

    /** Lit `version.json`, écrit par `tools/publier.mjs`. @throws JSONException s'il est abîmé. */
    fun parse(json: JSONObject): Release {
        val release = Release(json.getInt("code"), json.getLong("size"), json.optJSONArray("changes")?.let { list ->
            (0 until minOf(list.length(), MAX_CHANGES)).map { list.optString(it).filter { c -> !c.isISOControl() }.trim().take(MAX_LENGTH) }
        }.orEmpty().filter { it.isNotEmpty() })
        if (release.code < OLDEST || release.size !in 1..MAX_APK_BYTES) throw JSONException("Version invalide")
        return release
    }

    /** « version du 28 décembre à 09:12 », avec l'année si ce n'est plus celle de [now]. */
    fun name(code: Int, zone: TimeZone, now: Long): String {
        if (code < OLDEST) return "version compilée sans Git"
        fun text(pattern: String, time: Long) = SimpleDateFormat(pattern, Locale.FRANCE).apply { timeZone = zone }.format(Date(time))
        val time = code * UNIT_MS
        val year = if (text("yyyy", time) == text("yyyy", now)) "" else " yyyy"
        val date = text("d MMMM$year 'à' HH:mm", time)
        return "version du ${if (date.startsWith("1 ")) "1er" + date.drop(1) else date}"
    }

    private const val UNIT_MS = 10_000L

    /** Le 1er janvier 2025, avant le premier commit du projet. Compilée sans Git, une version porte le numéro 1. */
    private const val OLDEST = 173_568_960
    private const val MAX_APK_BYTES = 50L * 1024 * 1024
    private const val MAX_CHANGES = 12
    private const val MAX_LENGTH = 120
}
