package io.github.mak45.cadre.config

import org.json.JSONArray
import org.json.JSONObject

/**
 * Un réglage, décrit une seule fois.
 *
 * L'écran tactile du cadre et la page du téléphone fabriquent tous les deux leur formulaire à partir
 * de cette description : ajouter un `Field` suffit pour qu'il apparaisse aux deux endroits.
 */
sealed class Field(val key: String, val label: String, val help: String) {
    abstract val kind: String
    abstract val default: Any

    /** Lit une valeur reçue (fichier, téléphone). Renvoie null si elle est invalide ; ne lève jamais d'erreur. */
    abstract fun parse(raw: Any?): Any?

    open fun toJson(value: Any): Any = value

    open fun describe(): JSONObject = JSONObject()
        .put("key", key)
        .put("kind", kind)
        .put("label", label)
        .put("help", help)
        .put("default", toJson(default))
}

class Toggle(key: String, label: String, override val default: Boolean, help: String = "") : Field(key, label, help) {
    override val kind = "toggle"
    override fun parse(raw: Any?): Any? = raw as? Boolean
}

class Option(val value: String, val label: String)

class Choice(
    key: String,
    label: String,
    val options: List<Option>,
    override val default: String,
    help: String = "",
) : Field(key, label, help) {
    override val kind = "choice"

    override fun parse(raw: Any?): Any? {
        val text = raw?.toString()
        return options.firstOrNull { it.value == text }?.value
    }

    override fun describe(): JSONObject = super.describe().put(
        "options",
        JSONArray().also { list ->
            options.forEach { list.put(JSONObject().put("value", it.value).put("label", it.label)) }
        },
    )
}

class Slider(
    key: String,
    label: String,
    val min: Int,
    val max: Int,
    val step: Int,
    val unit: String,
    override val default: Int,
    help: String = "",
) : Field(key, label, help) {
    override val kind = "slider"

    override fun parse(raw: Any?): Any? {
        val number = when (raw) {
            is Number -> raw.toInt()
            is String -> raw.toIntOrNull()
            else -> null
        }
        return number?.coerceIn(min, max)
    }

    override fun describe(): JSONObject =
        super.describe().put("min", min).put("max", max).put("step", step).put("unit", unit)
}

class Text(
    key: String,
    label: String,
    override val default: String = "",
    val hint: String = "",
    help: String = "",
) : Field(key, label, help) {
    override val kind = "text"
    override fun parse(raw: Any?): Any? = (raw as? String)?.let(::cleanText)?.take(MAX_LENGTH)
    override fun describe(): JSONObject = super.describe().put("hint", hint)

    private companion object {
        const val MAX_LENGTH = 60
    }
}

/** Adresse http(s). Une adresse sans protocole (« 192.168.1.20:8090 ») est complétée en http://. */
class Url(
    key: String,
    label: String,
    val hint: String = "",
    help: String = "",
) : Field(key, label, help) {
    override val kind = "url"
    override val default = ""

    override fun parse(raw: Any?): Any? {
        val text = (raw as? String)?.let(::cleanText) ?: return null
        if (text.isEmpty()) return text
        if (text.length > MAX_LENGTH || text.any { it.isWhitespace() }) return null
        val full = if ("://" in text) text else "http://$text"
        val scheme = full.substringBefore("://").lowercase()
        val authority = full.substringAfter("://").takeWhile { it !in "/?#" }
        return if (scheme in SCHEMES && AUTHORITY.matches(authority)) full else null
    }

    override fun describe(): JSONObject = super.describe().put("hint", hint)

    private companion object {
        const val MAX_LENGTH = 1000
        val SCHEMES = setOf("http", "https")

        /** [utilisateur@]nom-ou-ip[:port] ; écarte « javascript:alert(1) » et les fautes de frappe. */
        val AUTHORITY = Regex("""(?:[^@\s]+@)?(?:\[[0-9a-fA-F:.]+]|[\p{L}\p{N}._-]+)(?::\d{1,5})?""")
    }
}

/** Heure de la journée, « HH:MM ». */
class Time(key: String, label: String, override val default: String, help: String = "") : Field(key, label, help) {
    override val kind = "time"
    override fun parse(raw: Any?): Any? = (raw as? String)?.takeIf { minutes(it) != null }

    companion object {
        /** Nombre de minutes depuis minuit, ou null si le texte n'est pas une heure valide. */
        fun minutes(text: String): Int? {
            if (text.length != 5 || text[2] != ':') return null
            val hour = text.substring(0, 2).toIntOrNull() ?: return null
            val minute = text.substring(3).toIntOrNull() ?: return null
            return if (hour in 0..23 && minute in 0..59) hour * 60 + minute else null
        }
    }
}

/** Dossier de photos, relatif à la racine de la carte. Vide = toute la carte. */
class Folder(key: String, label: String, help: String = "") : Field(key, label, help) {
    override val kind = "folder"
    override val default = ""

    override fun parse(raw: Any?): Any? {
        val parts = (raw as? String)?.let(::cleanText)?.split('/')?.filter { it.isNotEmpty() } ?: return null
        return if (parts.any { it == "." || it == ".." }) null else parts.joinToString("/")
    }
}

/** Code à chiffres qui protège la télécommande. Vide = à générer au premier démarrage. */
class Pin(key: String, label: String, help: String = "") : Field(key, label, help) {
    override val kind = "pin"
    override val default = ""
    override fun parse(raw: Any?): Any? =
        raw?.toString()?.takeIf { it.length in 4..8 && it.all { c -> c in '0'..'9' } }
}

/** Un lieu pour la météo. `name` vide = aucun lieu choisi. */
data class Place(val name: String, val latitude: Double, val longitude: Double) {
    val isSet: Boolean get() = name.isNotEmpty()

    fun toJson(): JSONObject =
        JSONObject().put("name", name).put("latitude", latitude).put("longitude", longitude)

    companion object {
        val NONE = Place("", 0.0, 0.0)
    }
}

class PlaceField(key: String, label: String, help: String = "") : Field(key, label, help) {
    override val kind = "place"
    override val default = Place.NONE

    override fun parse(raw: Any?): Any? {
        val json = raw as? JSONObject ?: return null
        val name = cleanText(json.optString("name")).take(80)
        val latitude = json.optDouble("latitude")
        val longitude = json.optDouble("longitude")
        val valid = name.isNotEmpty() && latitude in -90.0..90.0 && longitude in -180.0..180.0
        return if (valid) Place(name, latitude, longitude) else null
    }

    override fun toJson(value: Any): Any = (value as Place).toJson()
}

private fun cleanText(text: String): String = text.filter { !it.isISOControl() }.trim()
