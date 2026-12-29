package io.github.mak45.cadre.ui

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import io.github.mak45.cadre.CadreApp
import io.github.mak45.cadre.config.Config
import io.github.mak45.cadre.config.Schema
import io.github.mak45.cadre.config.ScreenKind
import io.github.mak45.cadre.config.Slider
import io.github.mak45.cadre.engine.Stage
import io.github.mak45.cadre.engine.type
import io.github.mak45.cadre.ui.Ui.add
import io.github.mak45.cadre.update.Releases
import org.json.JSONObject

/** Le menu et les réglages, par-dessus l'écran en cours. Créés à l'ouverture, jetés à la fermeture. */
class Panels(context: Context, private val app: CadreApp, private val stage: Stage) : FrameLayout(context) {
    private var settings: SettingsPanel? = null
    private var sheet: View? = null
    private val memory = MenuMemory(context)
    private val autoClose = Runnable { close() }

    /** Ce que le menu ouvert dit des mises à jour. */
    private var updateNews: String? = null

    val isOpen: Boolean get() = childCount > 0

    fun openMenu() {
        replaceWith(null)
        val shade = View(context).apply { setOnClickListener { close() } }
        addView(shade, MATCH_PARENT, MATCH_PARENT)
        sheet = menu().also { addView(it, LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM)) }
        stage.refresh()
    }

    /** Ouvre une section des réglages. [screen] : aller droit aux réglages de cet écran. */
    fun openSettings(section: String, screen: String? = null) {
        val panel = SettingsPanel(context, app, this, memory, section, screen)
        replaceWith(panel)
        addView(panel, MATCH_PARENT, MATCH_PARENT)
        stage.refresh()
    }

    fun close() {
        if (!isOpen) return
        replaceWith(null)
        memory.clear()
        app.main.removeCallbacks(autoClose)
        stage.refresh()
    }

    /** Un cran en arrière : d'un écran vers la liste, sinon fermeture. */
    fun back() {
        if (settings?.back() != true) close()
    }

    private fun replaceWith(panel: SettingsPanel?) {
        removeAllViews()
        settings = panel
        sheet = null
        restartTimer()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        stage.makeRoom(sheet?.height ?: 0)
    }

    /** Les réglages ont changé, ici ou depuis le téléphone : on redessine sans fermer. */
    fun rebuild() {
        if (isOpen) settings?.rebuild() ?: openMenu()
    }

    /** Une mise à jour avance. On ne redessine que si ça se voit : le doigt tient peut-être un curseur. */
    fun onUpdate() {
        val panel = settings
        if (panel != null) panel.onUpdate() else if (isOpen && updateNews != newsOfUpdate()) openMenu()
    }

    /** Null si le cadre est à jour, ou s'il s'occupera de tout. */
    private fun newsOfUpdate(): String? {
        val state = app.updater.state
        val release = state.waiting ?: return null
        if (app.updater.installsAlone && !state.isBusy) return null
        return state.status(app.zone).ifEmpty { "Nouvelle ${Releases.name(release.code, app.zone, System.currentTimeMillis())}" }
    }

    /** Sans activité, le cadre redevient un cadre. */
    private fun restartTimer() {
        app.main.removeCallbacks(autoClose)
        app.main.postDelayed(autoClose, if (settings == null) MENU_TIMEOUT_MS else SETTINGS_TIMEOUT_MS)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (isOpen) restartTimer()
        return super.dispatchTouchEvent(event)
    }

    private fun menu(): View {
        val config = app.store.current
        val sheet = Ui.column(context).apply {
            setPadding(dp(24), dp(20), dp(24), dp(20))
            background = Ui.rounded(Color.rgb(0x12, 0x16, 0x1D), dp(24).toFloat())
            isClickable = true // un appui à côté d'un bouton ne ferme pas le menu
        }
        if (app.safeMode) {
            sheet.add(Ui.text(context, "Mode sans échec : l'affichage a planté plusieurs fois de suite.", 18f, Ui.WARNING), gap = 12)
            val resume = Ui.button(context, "Reprendre l'affichage normal", primary = true) { close(); app.leaveSafeMode() }
            sheet.add(Ui.row(context).add(resume), gap = 16)
        }
        updateNews = newsOfUpdate()?.also { news ->
            val line = Ui.row(context).add(Ui.text(context, news, 18f), gap = 12, weight = 1f)
            if (!app.updater.state.isBusy) {
                line.add(Ui.button(context, "Détails") { openSettings("update") }, gap = 8)
                    .add(Ui.button(context, "Installer", primary = true) { app.updater.install() })
            }
            sheet.add(line, gap = 16)
        }
        sheet.add(modes(config), gap = 16)
        val screen = config.screen(config.pinned.ifEmpty { stage.shownScreen })
        val plays = config.pinned.isEmpty() || screen?.kind?.plays == true
        screen?.kind?.gallery?.let { field ->
            val styles = Pieces.gallery(context, memory, field, screen.values.text(field.key)) { value ->
                app.store.update { it.change(screen.id, field.key, value) }
            }
            sheet.add(styles, gap = 16)
        }
        return sheet.add(controls(config, plays))
    }

    /**
     * Ce que le cadre sait afficher : le défilement, chaque écran déjà réglé, puis les types d'écran encore jamais utilisés.
     * Un nouveau type apparaît donc ici sans rien changer à ce fichier.
     */
    private fun modes(config: Config): View {
        val shelf = Shelf(context, "modes", memory)
        val rotating = config.pinned.isEmpty()
        val rotation = Pieces.tile(context, Schema.ROTATION_ICON, "Défilement", if (rotating) "Régler" else "À tour de rôle", rotating) {
            if (rotating) openSettings("screens") else pin("")
        }
        shelf.add(rotation, rotating)
        for (screen in config.screens) {
            val pinned = screen.id == config.pinned
            val hint = when {
                pinned -> "Régler"
                screen.type.missing(app, screen) != null -> "À régler"
                screen.name != screen.kind.label -> screen.kind.label
                else -> config.distinction(screen)
            }
            shelf.add(
                Pieces.tile(context, screen.kind.icon, screen.name, hint, pinned) {
                    if (pinned) openSettings("screens", screen.id) else pin(screen.id)
                },
                pinned,
            )
        }
        for (kind in app.schema.kinds) if (config.screens.none { it.kind.id == kind.id }) {
            shelf.add(Pieces.tile(context, kind.icon, kind.label, "Ajouter", faded = true) { add(kind) })
        }
        return shelf
    }

    /** Affiche un écran, ou le défilement (""). Le menu reste, pour en changer, sauf devant un écran de passage : on veut le lire. */
    private fun pin(id: String) {
        val config = app.store.update(JSONObject().put("pinned", id))
        val screen = config.screen(id) ?: return
        if (screen.kind.isPassing && screen.type.missing(app, screen) == null) close()
    }

    /** Ajoute l'écran et l'affiche. S'il lui manque quelque chose, une adresse par exemple, on va droit à ses réglages. */
    private fun add(kind: ScreenKind) {
        val config = app.store.update { it.add(kind.id) }
        val screen = config.screen(config.pinned)?.takeIf { it.kind.id == kind.id } ?: return
        if (screen.type.missing(app, screen) != null) openSettings("screens", screen.id) else if (kind.isPassing) close()
    }

    /** [plays] : quelque chose défile, on propose donc de l'arrêter ou de passer à la suite. */
    private fun controls(config: Config, plays: Boolean): View {
        fun step(direction: Int) = { stage.next(direction); openMenu() }
        val playback = Ui.row(context)
        if (plays) {
            playback.add(Ui.symbol(context, "‹", "Précédent", step(-1)), gap = 8)
                .add(Ui.button(context, if (stage.paused) "Reprendre" else "Pause") { stage.setPaused(!stage.paused); openMenu() }, gap = 8)
                .add(Ui.symbol(context, "›", "Suivant", step(1)), gap = 20)
        }
        val brightness = app.schema.groups.first { it.id == "display" }.fields.first { it.key == "brightness" } as Slider
        val bar = FieldForm(context, app, memory).bar(brightness, config["display"].int("brightness"), stage::previewBrightness) { value ->
            app.store.update(JSONObject().put("display", JSONObject().put("brightness", value)))
        }
        playback.add(Ui.text(context, "Luminosité", 16f, Ui.FAINT), gap = 4).add(bar, gap = 16, weight = 1f)
        val doors = Ui.row(context)
            .add(Ui.button(context, "Téléphone") { openSettings("remote") }, gap = 8)
            .add(Ui.button(context, "Réglages", primary = true) { openSettings("screens") })
        if (resources.configuration.screenWidthDp >= WIDE_DP) return playback.add(doors)
        return Ui.column(context).add(playback, gap = 12).add(doors.apply { gravity = Gravity.END })
    }

    private fun dp(value: Int) = Ui.dp(context, value)

    private companion object {
        const val MENU_TIMEOUT_MS = 20_000L
        const val SETTINGS_TIMEOUT_MS = 5 * 60_000L
        const val WIDE_DP = 960
    }
}
