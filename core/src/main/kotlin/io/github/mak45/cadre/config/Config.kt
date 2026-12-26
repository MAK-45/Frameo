package io.github.mak45.cadre.config

import org.json.JSONArray
import org.json.JSONObject

/** Un groupe de réglages généraux (affichage, nuit, météo…). */
class Group(val id: String, val label: String, val fields: List<Field>) {
    init {
        requireDistinct(id, fields.map { it.key })
    }
}

/** Un type d'écran (photos, horloge…) vu du côté des réglages. */
open class ScreenKind(val id: String, val label: String, val about: String, val fields: List<Field>) {
    init {
        requireDistinct(id, listOf("id", "type") + (Screen.COMMON + fields).map { it.key })
    }
}

/** Deux réglages de même clé s'écraseraient en silence : autant le savoir au premier lancement. */
private fun requireDistinct(owner: String, keys: List<String>) {
    val twice = keys.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
    require(twice.isEmpty()) { "« $owner » : clé de réglage déjà prise ${twice.joinToString()}" }
}

/** Valeurs validées par leur description. Immuable. */
class Values private constructor(private val fields: List<Field>, private val map: Map<String, Any>) {
    constructor(fields: List<Field>, raw: JSONObject?) :
        this(fields, fields.associate { it.key to (it.parse(raw?.opt(it.key)) ?: it.default) })

    fun on(key: String): Boolean = map.getValue(key) as Boolean
    fun text(key: String): String = map.getValue(key) as String
    fun int(key: String): Int = map.getValue(key).toString().toInt()
    fun place(key: String): Place = map.getValue(key) as Place

    /** Valeur au format JSON, telle que l'attend [Field.parse]. */
    fun json(field: Field): Any = field.toJson(map.getValue(field.key))

    fun toJson(): JSONObject = JSONObject().also { json -> fields.forEach { json.put(it.key, json(it)) } }

    /** Remplace les valeurs présentes et valides dans [patch] ; le reste ne bouge pas. */
    fun merge(patch: JSONObject): Values =
        Values(fields, fields.associate { it.key to (it.parse(patch.opt(it.key)) ?: map.getValue(it.key)) })

    override fun equals(other: Any?): Boolean = other is Values && other.map == map
    override fun hashCode(): Int = map.hashCode()
}

/** Un écran de la liste : un type, et ses réglages. */
class Screen(val id: String, val kind: ScreenKind, val values: Values) {
    val name: String get() = values.text("name").ifEmpty { kind.label }
    val enabled: Boolean get() = values.on("enabled")
    val seconds: Int get() = values.int("seconds")

    fun toJson(): JSONObject = values.toJson().put("id", id).put("type", kind.id)

    override fun equals(other: Any?): Boolean =
        other is Screen && other.id == id && other.kind.id == kind.id && other.values == values

    override fun hashCode(): Int = id.hashCode() * 31 + values.hashCode()

    companion object {
        /** Réglages communs à tous les types d'écran. */
        val COMMON: List<Field> = listOf(
            Text("name", "Nom", hint = "Pour le reconnaître dans la liste"),
            Toggle("enabled", "Dans le défilement", true),
            Choice(
                "seconds", "Durée à l'écran",
                listOf(
                    Option("15", "15 s"), Option("30", "30 s"), Option("60", "1 min"), Option("120", "2 min"),
                    Option("300", "5 min"), Option("600", "10 min"), Option("1800", "30 min"), Option("3600", "1 h"),
                ),
                default = "300",
                help = "Avant de passer à l'écran suivant du défilement.",
            ),
        )
    }
}

/** Tout ce qui est réglable : les groupes généraux et les types d'écran connus. */
class Schema(val groups: List<Group>, val kinds: List<ScreenKind>) {
    fun kind(id: String): ScreenKind? = kinds.firstOrNull { it.id == id }

    fun describe(): JSONObject = JSONObject()
        .put(
            "groups",
            JSONArray().also { list ->
                groups.forEach {
                    list.put(JSONObject().put("id", it.id).put("label", it.label).put("fields", describe(it.fields)))
                }
            },
        )
        .put(
            "screenTypes",
            JSONArray().also { list ->
                kinds.forEach {
                    list.put(
                        JSONObject().put("id", it.id).put("label", it.label).put("about", it.about)
                            .put("fields", describe(Screen.COMMON + it.fields)),
                    )
                }
            },
        )

    private fun describe(fields: List<Field>) = JSONArray().also { list -> fields.forEach { list.put(it.describe()) } }
}

/**
 * Photographie complète et immuable des réglages.
 *
 * [pinned] est l'identifiant de l'écran épinglé, ou "" quand les écrans défilent.
 */
class Config private constructor(
    private val schema: Schema,
    val revision: Int,
    val pinned: String,
    val screens: List<Screen>,
    private val groups: Map<String, Values>,
) {
    operator fun get(group: String): Values = groups.getValue(group)

    fun screen(id: String): Screen? = screens.firstOrNull { it.id == id }

    fun toJson(): JSONObject {
        val json = JSONObject().put("version", VERSION).put("revision", revision).put("pinned", pinned)
        json.put("screens", JSONArray().also { list -> screens.forEach { list.put(it.toJson()) } })
        groups.forEach { (id, values) -> json.put(id, values.toJson()) }
        return json
    }

    /**
     * Applique une modification partielle, par exemple `{"night":{"enabled":true}}`.
     *
     * `screens`, s'il est présent, donne la nouvelle liste et son ordre : un écran absent est supprimé.
     * Une valeur invalide est ignorée, l'ancienne reste. Renvoie `this` si rien ne change.
     */
    fun merge(patch: JSONObject): Config {
        val newScreens = patch.optJSONArray("screens")?.let { parseScreens(schema, it, screens) } ?: screens
        val newGroups = groups.mapValues { (id, values) -> patch.optJSONObject(id)?.let(values::merge) ?: values }
        val newPinned = validPin(if (patch.has("pinned")) patch.optString("pinned") else pinned, newScreens)
        if (newScreens == screens && newGroups == groups && newPinned == pinned) return this
        return Config(schema, revision + 1, newPinned, newScreens, newGroups)
    }

    companion object {
        const val VERSION = 1
        const val MAX_SCREENS = 20

        fun parse(schema: Schema, json: JSONObject): Config {
            val screens = json.optJSONArray("screens")?.let { parseScreens(schema, it, emptyList()) }.orEmpty()
            val groups = schema.groups.associate { it.id to Values(it.fields, json.optJSONObject(it.id)) }
            return Config(schema, json.optInt("revision", 1), validPin(json.optString("pinned"), screens), screens, groups)
        }

        private fun validPin(id: String, screens: List<Screen>) = if (screens.any { it.id == id }) id else ""

        private fun parseScreens(schema: Schema, list: JSONArray, previous: List<Screen>): List<Screen> {
            val result = ArrayList<Screen>()
            for (i in 0 until minOf(list.length(), MAX_SCREENS)) {
                val json = list.optJSONObject(i) ?: continue
                val kind = schema.kind(json.optString("type")) ?: continue
                val wanted = json.optString("id").filter { it.isLetterOrDigit() || it == '-' }.take(24)
                val id = if (wanted.isNotEmpty() && result.none { it.id == wanted }) wanted else freeId(kind.id, result)
                val known = previous.firstOrNull { it.id == id && it.kind.id == kind.id }
                result += Screen(id, kind, known?.values?.merge(json) ?: Values(Screen.COMMON + kind.fields, json))
            }
            return result
        }

        private fun freeId(type: String, taken: List<Screen>): String {
            var n = 1
            while (taken.any { it.id == "$type-$n" }) n++
            return "$type-$n"
        }
    }
}
