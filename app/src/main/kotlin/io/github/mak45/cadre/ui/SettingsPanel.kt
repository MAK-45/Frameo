package io.github.mak45.cadre.ui

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.ScrollView
import io.github.mak45.cadre.CadreApp
import io.github.mak45.cadre.config.Screen
import io.github.mak45.cadre.config.ScreenKind
import io.github.mak45.cadre.engine.type
import io.github.mak45.cadre.system.CrashLog
import io.github.mak45.cadre.system.DeviceInfo
import io.github.mak45.cadre.system.ReturnButton
import io.github.mak45.cadre.ui.Ui.add
import io.github.mak45.cadre.update.Releases
import org.json.JSONArray
import org.json.JSONObject

/** Réglages en plein écran : sections à gauche, contenu à droite. */
class SettingsPanel(
    context: Context, private val app: CadreApp, private val panels: Panels, memory: MenuMemory, private var section: String,
    /** Écran en cours de modification dans la section « Écrans », ou null pour la liste. */
    private var editing: String?,
) : LinearLayout(context) {

    private val form = FieldForm(context, app, memory)
    private val menu = Ui.column(context)
    private val scroll = ScrollView(context)

    init {
        orientation = HORIZONTAL
        setBackgroundColor(Ui.BACKGROUND) // opaque : rien à redessiner derrière
        isClickable = true
        val menuScroll = ScrollView(context).apply { addView(menu) }
        menu.setPadding(dp(16), dp(20), dp(8), dp(20))
        addView(menuScroll, LayoutParams(dp(240), MATCH_PARENT))
        addView(scroll, LayoutParams(0, MATCH_PARENT, 1f))
        rebuild()
    }

    /** Reconstruit le contenu avec les réglages actuels, sans perdre la position de défilement. */
    fun rebuild() {
        val position = scroll.scrollY
        menu.removeAllViews()
        val sections = listOf("screens" to "Écrans") + app.schema.groups.map { it.id to it.label } +
            listOf("tablet" to "Tablette", "info" to "Infos")
        sections.forEachIndexed { i, (id, label) ->
            menu.add(
                Ui.text(context, label, 19f, if (id == section) Ui.ACCENT else Ui.INK).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    minHeight = dp(56)
                    setPadding(dp(18), 0, dp(12), 0)
                    background = Ui.pressable(if (id == section) Ui.CARD else Color.TRANSPARENT, dp(14).toFloat())
                    setOnClickListener { show(id) }
                },
                gap = if (i == sections.lastIndex) 16 else 4,
            )
        }
        menu.add(Ui.button(context, "Fermer") { panels.close() })

        val content = Ui.column(context).apply { setPadding(dp(16), dp(24), dp(28), dp(28)) }
        when (section) {
            "screens" -> editing?.let(app.store.current::screen)?.let { buildScreen(content, it) } ?: buildScreens(content)
            "tablet" -> buildTablet(content)
            "info" -> buildInfo(content)
            else -> buildGroup(content)
        }
        scroll.removeAllViews()
        scroll.addView(content, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        scroll.post { scroll.scrollTo(0, position) }
    }

    /** Une mise à jour avance : seule sa section en parle. */
    fun onUpdate() {
        if (section == "update") rebuild()
    }

    /** Revient de l'écran modifié vers la liste. Renvoie faux si on y est déjà. */
    fun back(): Boolean {
        if (editing == null) return false
        editing = null
        rebuild()
        return true
    }

    private fun show(id: String) {
        section = id
        editing = null
        scroll.scrollTo(0, 0)
        rebuild()
    }

    private fun buildGroup(content: LinearLayout) {
        val group = app.schema.groups.first { it.id == section }
        content.add(Ui.title(context, group.label), gap = 16)
        content.add(
            form.rows(group.fields, app.store.current[group.id]) { key, value ->
                app.store.update(JSONObject().put(group.id, JSONObject().put(key, value)))
            },
            gap = 16,
        )
        when (group.id) {
            "remote" -> buildQr(content)
            "update" -> buildUpdate(content)
        }
    }

    /** La version qui tourne, celle qui attend, et de quoi ne pas attendre la prochaine recherche. */
    private fun buildUpdate(content: LinearLayout) {
        val state = app.updater.state
        val now = System.currentTimeMillis()
        val status = listOf("Sur ce cadre : ${Releases.name(state.installed, app.zone, now)}.", state.status(app.zone))
        content.add(Ui.text(context, status.joinToString("\n").trim(), 18f), gap = 16)
        val release = state.waiting
        if (release != null) {
            content.add(Ui.text(context, "Nouvelle ${Releases.name(release.code, app.zone, now)}", 20f, Ui.ACCENT), gap = 6)
            release.changes.forEach { content.add(Ui.text(context, "•  $it", 18f), gap = 4) }
        }
        state.trouble?.let { content.add(Ui.text(context, it.message, 18f, Ui.WARNING).apply { setPadding(0, dp(8), 0, 0) }, gap = 4) }
        if (!state.isBusy) {
            val buttons = Ui.row(context).apply { setPadding(0, dp(12), 0, dp(12)) }
            if (release != null) buttons.add(Ui.button(context, "Installer", primary = true) { app.updater.install() }, gap = 12)
            content.add(buttons.add(Ui.button(context, "Chercher maintenant") { app.updater.search() }))
        }
        content.add(Ui.text(context, app.updater.hint(), 16f, Ui.FAINT))
    }

    private fun buildQr(content: LinearLayout) {
        val remote = app.store.current["remote"]
        if (!remote.on("enabled")) return
        val address = app.remote.address()
        if (address == null) {
            content.add(Ui.text(context, "Le cadre n'est pas connecté au Wi-Fi.", 18f, Ui.WARNING), gap = 16)
            content.add(leftAligned(Ui.button(context, "Réglages Wi-Fi d'Android") { open(Settings.ACTION_WIFI_SETTINGS) }))
            return
        }
        val steps = Ui.column(context)
            .add(Ui.text(context, "Scanne ce code avec l'appareil photo du téléphone.", 20f), gap = 12)
            .add(Ui.text(context, "Le téléphone doit être sur le même Wi-Fi.", 16f, Ui.FAINT), gap = 20)
            .add(Ui.text(context, "Ou ouvre cette adresse :", 16f, Ui.FAINT), gap = 4)
            .add(Ui.text(context, address, 20f, Ui.ACCENT))
        val link = "$address/#code=${remote.text("pin")}"
        content.add(Ui.row(context).add(QrView(context, link, dp(260)), gap = 28).add(steps, weight = 1f))
    }

    private fun buildScreens(content: LinearLayout) {
        content.add(Ui.title(context, "Écrans"), gap = 6)
        content.add(Ui.text(context, "Ils défilent dans cet ordre. Touche un écran pour le régler.", 16f, Ui.FAINT), gap = 16)
        val config = app.store.current
        val screens = config.screens
        screens.forEachIndexed { i, screen ->
            val problem = screen.type.missing(app, screen)
            val place = if (!screen.enabled) "Hors du défilement" else if (screen.name != screen.kind.label) screen.kind.label else ""
            val detail = problem ?: listOf(config.distinction(screen), place).filter { it.isNotEmpty() }.joinToString("  ·  ")
            val row = entry(screen.name, detail, if (problem != null) Ui.WARNING else Ui.FAINT) { edit(screen.id) }
            if (i > 0) row.add(Ui.symbol(context, "↑", "Monter") { move(i, i - 1) })
            if (i < screens.lastIndex) row.add(Ui.symbol(context, "↓", "Descendre") { move(i, i + 1) })
            content.add(row, gap = 8)
        }
        content.add(leftAligned(Ui.button(context, "Ajouter un écran", primary = true) { chooseNewScreen() }).apply { setPadding(0, dp(8), 0, 0) })
    }

    /** Ligne à toucher : un nom et, dessous, ce qu'il y a à savoir. */
    private fun entry(name: String, detail: String, color: Int = Ui.FAINT, open: () -> Unit): LinearLayout {
        val names = Ui.column(context).add(Ui.text(context, name, 20f))
        if (detail.isNotEmpty()) names.add(Ui.text(context, detail, 15f, color))
        return Ui.row(context).apply {
            setPadding(dp(20), dp(12), dp(12), dp(12))
            background = Ui.pressable(Ui.CARD, dp(14).toFloat())
            setOnClickListener { open() }
        }.add(names, gap = 12, weight = 1f)
    }

    private fun buildScreen(content: LinearLayout, screen: Screen) {
        val header = Ui.row(context).add(Ui.symbol(context, "‹", "Retour") { back() }, gap = 16)
            .add(Ui.title(context, screen.name), weight = 1f)
        content.add(header, gap = 6)
        content.add(Ui.text(context, screen.kind.about, 16f, Ui.FAINT), gap = 16)
        screen.type.missing(app, screen)?.let { content.add(Ui.text(context, it, 18f, Ui.WARNING), gap = 16) }
        content.add(
            form.rows(screen.kind.allFields, screen.values) { key, value ->
                app.store.update { it.change(screen.id, key, value) }
            },
            gap = 16,
        )
        content.add(
            Ui.row(context)
                .add(Ui.button(context, "Afficher maintenant", primary = true) {
                    app.store.update(JSONObject().put("pinned", screen.id))
                    panels.close()
                }, gap = 12)
                .add(Ui.button(context, "Supprimer") { confirmDelete(screen) }),
        )
    }

    /** Le cadre reste une tablette Android : ses réglages à elle, et Frameo tant qu'on ne l'a pas désactivée. */
    private fun buildTablet(content: LinearLayout) {
        content.add(Ui.title(context, "Tablette"), gap = 6)
        val hint = "Tout reste accessible. Le bouton « Retour au cadre », en bas de l'écran, te ramène ici."
        content.add(Ui.text(context, hint, 16f, Ui.FAINT), gap = 16)
        content.add(entry("Réglages d'Android", "Date et heure, son, applis, stockage, à propos…") { open(Settings.ACTION_SETTINGS) }, gap = 8)
        content.add(entry("Wi-Fi", "Changer de réseau ou de mot de passe") { open(Settings.ACTION_WIFI_SETTINGS) }, gap = 8)
        if (DeviceInfo.isFrameoEnabled(context)) {
            content.add(entry("Frameo", "L'appli d'origine du cadre, avec ses propres réglages") { openFrameo() }, gap = 8)
        }
    }

    private fun buildInfo(content: LinearLayout) {
        val info = DeviceInfo.read(context)
        val photos = app.photos.state
        content.add(Ui.title(context, "Infos"), gap = 16)
        val lines = listOfNotNull(
            "Android" to "${info.getString("android")} (API ${info.getInt("api")})",
            "Modèle" to info.getString("model"),
            "Processeur" to info.getString("chip"),
            "Système" to info.getString("firmware"),
            "Écran" to info.getString("screen"),
            "Navigateur intégré" to info.getString("webview"),
            "Mémoire" to "${info.getInt("freeMb")} Mo libres sur ${info.getInt("ramMb")} Mo",
            "Cette appli" to "${Releases.name(app.updater.state.installed, app.zone, System.currentTimeMillis())}, " +
                "${info.getInt("appMb")} Mo utilisés",
            app.governor.takeIf { it.rate > 0 }?.let {
                "Horloges en relief" to "${it.rate} images par seconde, finesse ${Math.round(it.scale * 100)} %"
            },
            "Photos" to "${photos.index.size} ${if (photos.onCard) "sur la carte SD" else "en mémoire interne"}" +
                when (val ignored = photos.index.unreadable) {
                    0 -> ""
                    1 -> ", 1 HEIC ignorée"
                    else -> ", $ignored HEIC ignorées"
                },
        )
        lines.forEach { (name, value) ->
            content.add(
                Ui.row(context).add(Ui.text(context, name, 18f, Ui.FAINT).apply { minWidth = dp(200) }, gap = 12)
                    .add(Ui.text(context, value), weight = 1f),
                gap = 10,
            )
        }
        val crash = CrashLog.read(context)
        if (crash.isNotEmpty()) {
            content.add(Ui.text(context, "Dernière erreur", 18f, Ui.FAINT).apply { setPadding(0, dp(12), 0, 0) }, gap = 4)
            content.add(Ui.text(context, crash.lines().take(8).joinToString("\n"), 13f))
        }
    }

    private fun openFrameo() {
        val intent = context.packageManager.getLaunchIntentForPackage(DeviceInfo.FRAMEO_PACKAGE)
            ?: Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(DeviceInfo.FRAMEO_PACKAGE)
        panels.close()
        ReturnButton.open(context, intent)
    }

    private fun open(action: String) {
        panels.close()
        ReturnButton.open(context, Intent(action), returnAfter = AWAY_MS)
    }

    private fun chooseNewScreen() {
        val kinds = app.schema.kinds
        form.pick("Quel écran ajouter ?", kinds.map { "${it.label} — ${it.about}" }, -1) { choice ->
            val kind = kinds[choice]
            val twin = app.store.current.screens.firstOrNull { it.kind.id == kind.id }
            if (twin == null) addScreen(kind) else confirmSecond(kind, twin)
        }
    }

    /** On cherche souvent à régler un écran qu'on a déjà : un second du même type doit être voulu. */
    private fun confirmSecond(kind: ScreenKind, twin: Screen) {
        AlertDialog.Builder(context).setTitle("Tu as déjà l'écran « ${twin.name} »")
            .setMessage("Un second ne sert que si tu le règles autrement.")
            .setNegativeButton("En ajouter un autre") { _, _ -> addScreen(kind) }
            .setPositiveButton("Régler celui que j'ai") { _, _ -> edit(twin.id) }
            .show()
    }

    private fun addScreen(kind: ScreenKind) {
        val before = app.store.current.screens.map { it.id }.toSet()
        val screens = screensJson().put(JSONObject().put("type", kind.id))
        edit(app.store.update(JSONObject().put("screens", screens)).screens.firstOrNull { it.id !in before }?.id)
    }

    /** Ouvre les réglages d'un écran, ou la liste si [id] est null. */
    private fun edit(id: String?) {
        editing = id
        scroll.scrollTo(0, 0)
        rebuild()
    }

    private fun confirmDelete(screen: Screen) {
        AlertDialog.Builder(context).setTitle("Supprimer « ${screen.name} » ?")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Supprimer") { _, _ ->
                editing = null
                saveScreens { json -> json.takeIf { it.getString("id") != screen.id } }
            }.show()
    }

    private fun move(from: Int, to: Int) {
        val screens = app.store.current.screens.toMutableList()
        screens.add(to, screens.removeAt(from))
        app.store.update(JSONObject().put("screens", JSONArray(screens.map { it.toJson() })))
    }

    /** Réécrit la liste des écrans ; renvoyer null supprime l'écran. */
    private fun saveScreens(change: (JSONObject) -> JSONObject?) {
        val screens = JSONArray(app.store.current.screens.mapNotNull { change(it.toJson()) })
        app.store.update(JSONObject().put("screens", screens))
    }

    private fun screensJson() = JSONArray(app.store.current.screens.map { it.toJson() })

    private fun leftAligned(view: View) = Ui.row(context).apply { addView(view) }

    private fun dp(value: Int) = Ui.dp(context, value)

    private companion object {
        /** Sans contact pendant ce temps, on a sans doute fini avec les réglages d'Android. */
        const val AWAY_MS = 10 * 60_000L
    }
}
