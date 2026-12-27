package io.github.mak45.cadre.update

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Ce que l'appli est en train de faire. */
enum class UpdateStep(val message: String) {
    IDLE(""),
    SEARCHING("Recherche…"),
    DOWNLOADING("Téléchargement…"),
    INSTALLING("Installation… L'appli va redémarrer."),
    CONFIRMING("Android demande ton accord, sur l'écran du cadre."),
}

/** Pourquoi la dernière recherche ou la dernière installation a échoué. */
enum class UpdateTrouble(val message: String) {
    OFFLINE("Pas d'accès à Internet."),
    SERVICE("GitHub ne répond pas."),
    NOTHING("Aucune version n'est encore publiée."),
    STORAGE("Il n'y a plus de place dans la mémoire interne du cadre."),
    KEY("Cette version est signée avec une autre clé que l'appli installée. Il faut l'installer depuis le PC."),
    REFUSED("Android a refusé de l'installer."),
}

/** Où en sont les mises à jour. Immuable : la télécommande le lit depuis un autre thread. */
data class UpdateState(
    /** Numéro de la version qui tourne. */
    val installed: Int,
    val step: UpdateStep = UpdateStep.IDLE,
    /** Dernière version publiée connue. C'est peut-être celle qui tourne. */
    val latest: Release? = null,
    val trouble: UpdateTrouble? = null,
    /** Heure de la dernière recherche réussie. */
    val searchedAt: Long? = null,
) {
    /** La version à installer, ou null si celle qui tourne est la plus récente. */
    val waiting: Release? get() = latest?.takeIf { it.code > installed }

    val isBusy: Boolean get() = step != UpdateStep.IDLE

    /** Où on en est, en une phrase. Vide s'il n'y a rien à en dire. */
    fun status(zone: TimeZone): String {
        val time = searchedAt
        return when {
            isBusy -> step.message
            time == null || waiting != null -> ""
            else -> "C'est la plus récente. Dernière recherche à ${SimpleDateFormat("HH:mm", Locale.FRANCE).apply { timeZone = zone }.format(Date(time))}."
        }
    }

    /**
     * Comment s'installent les nouvelles versions. [alone] : celle qui attend le fera d'elle-même. [trusted] : Android laisse
     * l'appli installer sans demander.
     */
    fun hint(alone: Boolean, trusted: Boolean): String = when {
        alone -> "Elle s'installera toute seule, dès que personne ne touchera plus au cadre."
        trusted -> ""
        else -> "À chaque nouvelle version, Android demande ton accord sur l'écran du cadre. Pour t'en passer, branche-le une fois " +
            "au PC et lance :\nnode tools/cadre.mjs automatiser"
    }

    /** Résumé pour la télécommande. */
    fun describe(alone: Boolean, trusted: Boolean, zone: TimeZone, now: Long): JSONObject = JSONObject()
        .put("installed", installed)
        .put("version", Releases.name(installed, zone, now))
        .put("waiting", waiting?.let { Releases.name(it.code, zone, now) })
        .put("changes", JSONArray(waiting?.changes.orEmpty()))
        .put("status", status(zone))
        .put("trouble", trouble?.message)
        .put("hint", hint(alone, trusted))
        .put("alone", alone)
        .put("busy", isBusy)
}
