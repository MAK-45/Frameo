package io.github.mak45.cadre.config

import org.json.JSONArray
import org.json.JSONObject

/** Un groupe de réglages généraux (affichage, nuit, météo…). */
class Group(val id: String, val label: String, val fields: List<Field>) {
    init {
        requireDistinct(id, fields.map { it.key })
        requireReachable(id, fields)
    }
}

/**
 * Un type d'écran (photos, horloge…) vu du côté des réglages.
 *
 * [icon] est son pictogramme dans les menus, tracé au trait sur une grille de 24 × 24. Voir
 * [trace][io.github.mak45.cadre.shape.trace]. [plays] : il défile de lui-même, comme un diaporama. Pause et Suivant
 * servent alors même quand il est seul à l'écran.
 */
open class ScreenKind(
    val id: String, val label: String, val about: String, val fields: List<Field>, val icon: String = "", val plays: Boolean = false,
) {
    /** Un écran de passage, qu'on consulte avant de partir. Voir [Screen.PASSING]. */
    val isPassing: Boolean = fields.any { it.key == Screen.STAY }

    /** Ses réglages à lui, puis ceux que tous les écrans partagent. */
    val allFields: List<Field> = fields + Screen.common(rotates = !isPassing)

    /** Le choix illustré de cet écran, proposé directement dans le menu du cadre. */
    val gallery: Choice? = fields.filterIsInstance<Choice>().firstOrNull { it.isGallery }

    init {
        requireDistinct(id, listOf("id", "type") + allFields.map { it.key })
        requireReachable(id, allFields)
    }
}

/** Deux réglages de même clé s'écraseraient en silence : autant le savoir au premier lancement. */
private fun requireDistinct(owner: String, keys: List<String>) {
    val twice = keys.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
    require(twice.isEmpty()) { "« $owner » : clé de réglage déjà prise ${twice.joinToString()}" }
}

/** Un réglage caché pour toujours par une faute de frappe : autant le savoir au premier lancement. */
private fun requireReachable(owner: String, fields: List<Field>) = fields.forEach { field ->
    val condition = field.condition ?: return@forEach
    val possible = when (val other = fields.firstOrNull { it.key == condition.key }) {
        is Choice -> other.options.map { it.value }
        is Toggle -> listOf("true", "false")
        else -> emptyList()
    }
    require(possible.containsAll(condition.values)) {
        "« $owner » : la condition de « ${field.key} » ne correspond à aucun choix"
    }
}

/** Valeurs validées par leur description. Immuable. */
class Values private constructor(private val fields: List<Field>, private val map: Map<String, Any>) {
    constructor(fields: List<Field>, raw: JSONObject?) :
        this(fields, fields.associate { it.key to (it.parse(raw?.opt(it.key)) ?: it.default) })

    fun on(key: String): Boolean = map.getValue(key) as Boolean
    fun text(key: String): String = map.getValue(key) as String
    fun int(key: String): Int = map.getValue(key).toString().toInt()
    fun place(key: String): Place = map.getValue(key) as Place

    /** Vrai si [field] a un sens avec les valeurs actuelles, donc s'il faut le montrer. Il se cache avec celui dont il dépend. */
    fun shows(field: Field): Boolean {
        val condition = field.condition ?: return true
        return map.getValue(condition.key).toString() in condition.values && shows(fields.first { it.key == condition.key })
    }

    /** Valeur au format JSON, telle que l'attend [Field.parse]. */
    fun json(field: Field): Any = field.toJson(map.getValue(field.key))

    fun toJson(): JSONObject = JSONObject().also { json -> fields.forEach { json.put(it.key, json(it)) } }

    /** Remplace les valeurs présentes et valides dans [patch] ; le reste ne bouge pas. */
    fun merge(patch: JSONObject): Values =
        Values(fields, fields.associate { it.key to (it.parse(patch.opt(it.key)) ?: map.getValue(it.key)) })

    /** Reprend à [other] tout ce qu'on y a réglé, c'est-à-dire ce qui n'a plus sa valeur d'origine. */
    fun completedBy(other: Values): Values =
        Values(fields, fields.associate { it.key to (other.map.getValue(it.key).takeIf { value -> value != it.default } ?: map.getValue(it.key)) })

    override fun equals(other: Any?): Boolean = other is Values && other.map == map
    override fun hashCode(): Int = map.hashCode()
}

/** Un écran de la liste : un type, et ses réglages. */
class Screen(val id: String, val kind: ScreenKind, val values: Values) {
    val name: String get() = values.text("name").ifEmpty { kind.label }
    val enabled: Boolean get() = values.on("enabled")
    val seconds: Int get() = values.int("seconds")

    /** Temps qu'un écran de passage reste affiché quand on l'a choisi, en millisecondes. Null pour ceux qui restent. */
    val stay: Long? get() = if (kind.isPassing) values.int(STAY).takeIf { it > 0 }?.let { it * 60_000L } else null

    fun toJson(): JSONObject = values.toJson().put("id", id).put("type", kind.id)

    /**
     * Vrai si les deux sont un même écran de passage, sans doute ajouté deux fois par mégarde : ils montrent la même chose, et on
     * ne leur a pas donné deux noms. Une clé ou une durée différente n'en fait pas deux écrans.
     */
    fun isTwinOf(other: Screen): Boolean {
        if (!kind.isPassing || other.kind.id != kind.id) return false
        val names = setOf(values.text("name"), other.values.text("name")) - ""
        val shown = kind.fields.filter { it !is Text && it !in PASSING }
        return names.size < 2 && shown.all { values.json(it).toString() == other.values.json(it).toString() }
    }

    override fun equals(other: Any?): Boolean =
        other is Screen && other.id == id && other.kind.id == kind.id && other.values == values

    override fun hashCode(): Int = id.hashCode() * 31 + values.hashCode()

    companion object {
        const val STAY = "stay"

        /**
         * Réglages d'un écran de passage, à ajouter aux siens. On le regarde avant de partir : il reste un moment, puis l'écran
         * devient noir, et un doigt ramène l'affichage habituel. Il ne défile donc pas, sauf si on le demande.
         */
        val PASSING: List<Field> = listOf(
            Choice(
                STAY, "Reste à l'écran",
                listOf(
                    Option("5", "5 min"), Option("10", "10 min"), Option("15", "15 min"), Option("20", "20 min"),
                    Option("30", "30 min"), Option("45", "45 min"), Option("60", "1 h"), Option("0", "Sans limite"),
                ),
                default = "20",
                help = "Puis l'écran devient noir. Pose un doigt dessus pour le rallumer.",
            ),
            Choice(
                "after", "Au réveil", listOf(Option("photos", "Photos"), Option("before", "Écran d'avant")), default = "photos",
                help = "Si les écrans défilaient, ils reprennent, photos en premier.",
            ),
        )

        /** Réglages communs à tous les types d'écran. */
        val COMMON: List<Field> = common(rotates = true)

        /** Les mêmes. [rotates] : il défile avec les autres dès qu'on l'ajoute. */
        fun common(rotates: Boolean): List<Field> = listOf(
            Text("name", "Nom", hint = "Pour le reconnaître dans la liste"),
            Toggle("enabled", "Dans le défilement", rotates),
            Choice(
                "seconds", "Durée à l'écran",
                listOf(
                    Option("15", "15 s"), Option("30", "30 s"), Option("60", "1 min"), Option("120", "2 min"),
                    Option("300", "5 min"), Option("600", "10 min"), Option("1800", "30 min"), Option("3600", "1 h"),
                ),
                default = "300",
                help = "Avant de passer à l'écran suivant du défilement.",
            ).onlyIf("enabled"),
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
                        JSONObject().put("id", it.id).put("label", it.label).put("about", it.about).put("icon", it.icon)
                            .put("plays", it.plays).put("fields", describe(it.fields)),
                    )
                }
            },
        )
        .put("commonFields", describe(Screen.COMMON))
        .put("rotationIcon", ROTATION_ICON)

    private fun describe(fields: List<Field>) = JSONArray().also { list -> fields.forEach { list.put(it.describe()) } }

    companion object {
        /** Pictogramme du défilement : deux flèches qui tournent. */
        const val ROTATION_ICON =
            "M5 10 A7.5 7.5 0 0 1 19 9.5 M19.5 4.5 L19.5 9.5 L14.5 9.5 M19 14 A7.5 7.5 0 0 1 5 14.5 M4.5 19.5 L4.5 14.5 L9.5 14.5"
    }
}

/**
 * Photographie complète et immuable des réglages.
 *
 * [pinned] est l'identifiant de l'écran épinglé, ou "" quand les écrans défilent. [before] est ce qu'il valait avant qu'on
 * choisisse un écran de passage : de quoi y revenir ensuite.
 */
class Config private constructor(
    private val schema: Schema,
    val revision: Int,
    val pinned: String,
    val before: String,
    val screens: List<Screen>,
    private val groups: Map<String, Values>,
) {
    operator fun get(group: String): Values = groups.getValue(group)

    fun screen(id: String): Screen? = screens.firstOrNull { it.id == id }

    /**
     * Ce qui distingue [screen] des autres écrans de même nom, pour ne pas voir deux fois la même touche dans les menus : ce qu'il
     * vaut pour le premier choix où ils diffèrent. Vide s'il est seul à s'appeler ainsi.
     */
    fun distinction(screen: Screen): String {
        val namesakes = screens.filter { it.kind.id == screen.kind.id && it.name == screen.name }
        val choices = screen.kind.fields.filterIsInstance<Choice>()
        val field = choices.firstOrNull { field -> namesakes.any { it.values.text(field.key) != screen.values.text(field.key) } }
        return field?.options?.first { it.value == screen.values.text(field.key) }?.label.orEmpty()
    }

    fun toJson(): JSONObject {
        val json = JSONObject().put("version", VERSION).put("revision", revision).put("pinned", pinned).put("before", before)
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
        val newBefore = when {
            newScreens.none { it.id == newPinned && it.kind.isPassing } -> ""
            screen(pinned)?.kind?.isPassing == true -> before // d'un écran de passage à l'autre, on n'a pas bougé
            else -> pinned
        }
        return Config(schema, revision + 1, newPinned, validPin(newBefore, newScreens), newScreens, newGroups)
    }

    /** Modification à passer à [merge] pour changer un seul réglage d'un seul écran. */
    fun change(screen: String, key: String, value: Any): JSONObject = JSONObject().put(
        "screens", JSONArray(screens.map { it.toJson().apply { if (it.id == screen) put(key, value) } }),
    )

    /** Modification à passer à [merge] pour ajouter un écran de type [kind] et l'afficher aussitôt. */
    fun add(kind: String): JSONObject {
        if (screens.size >= MAX_SCREENS) return JSONObject()
        val id = freeId(kind, screens)
        val list = JSONArray(screens.map { it.toJson() }).put(JSONObject().put("id", id).put("type", kind))
        return JSONObject().put("screens", list).put("pinned", id)
    }

    companion object {
        const val VERSION = 3
        const val MAX_SCREENS = 20

        /** Lit les réglages au démarrage. Un écran de passage ne survit pas à une coupure de courant : on retrouve celui d'avant. */
        fun parse(schema: Schema, json: JSONObject): Config {
            val version = json.optInt("version", VERSION)
            if (version < 2) stopRotatingPassingScreens(schema, json)
            if (version < 3) joinTwins(schema, json)
            val screens = json.optJSONArray("screens")?.let { parseScreens(schema, it, emptyList()) }.orEmpty()
            val groups = schema.groups.associate { it.id to Values(it.fields, json.optJSONObject(it.id)) }
            val pinned = validPin(json.optString("pinned"), screens)
            val before = validPin(json.optString("before"), screens)
            val isOver = screens.any { it.id == pinned && it.stay != null }
            return Config(schema, json.optInt("revision", 1), if (isOver) before else pinned, if (isOver) "" else before, screens, groups)
        }

        /** Dans la version 1, les trains défilaient d'office avec le reste : personne ne l'avait demandé. */
        private fun stopRotatingPassingScreens(schema: Schema, json: JSONObject) {
            val screens = json.optJSONArray("screens") ?: return
            for (i in 0 until screens.length()) {
                val screen = screens.optJSONObject(i) ?: continue
                if (schema.kind(screen.optString("type"))?.isPassing == true) screen.remove("enabled")
            }
        }

        /** Avant la version 3, on ajoutait vite les trains deux fois sans le vouloir. Le premier reste, avec ce qu'on a réglé sur l'autre. */
        private fun joinTwins(schema: Schema, json: JSONObject) {
            val screens = json.optJSONArray("screens")?.let { parseScreens(schema, it, emptyList()) } ?: return
            val kept = ArrayList<Screen>()
            for (screen in screens) {
                val twin = kept.indexOfFirst(screen::isTwinOf)
                if (twin < 0) {
                    kept += screen
                    continue
                }
                kept[twin] = kept[twin].let { Screen(it.id, it.kind, it.values.completedBy(screen.values)) }
                for (key in listOf("pinned", "before")) if (json.optString(key) == screen.id) json.put(key, kept[twin].id)
            }
            json.put("screens", JSONArray(kept.map { it.toJson() }))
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
                result += Screen(id, kind, known?.values?.merge(json) ?: Values(kind.allFields, json))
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
