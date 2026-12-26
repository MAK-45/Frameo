package io.github.mak45.cadre.ui

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import io.github.mak45.cadre.CadreApp
import io.github.mak45.cadre.config.Slider
import io.github.mak45.cadre.engine.Stage
import io.github.mak45.cadre.ui.Ui.add
import org.json.JSONObject

/** Le menu et les réglages, par-dessus l'écran en cours. Créés à l'ouverture, jetés à la fermeture. */
class Panels(context: Context, private val app: CadreApp, private val stage: Stage) : FrameLayout(context) {
    private var settings: SettingsPanel? = null
    private val autoClose = Runnable { close() }

    val isOpen: Boolean get() = childCount > 0

    fun openMenu() {
        replaceWith(null)
        val shade = View(context).apply { setOnClickListener { close() } }
        addView(shade, MATCH_PARENT, MATCH_PARENT)
        addView(menu(), LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
        stage.refresh()
    }

    fun openSettings(section: String) {
        val panel = SettingsPanel(context, app, this, section)
        replaceWith(panel)
        addView(panel, MATCH_PARENT, MATCH_PARENT)
        stage.refresh()
    }

    fun close() {
        if (!isOpen) return
        replaceWith(null)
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
        restartTimer()
    }

    /** Les réglages ont changé, ici ou depuis le téléphone : on redessine sans fermer. */
    fun rebuild() {
        if (isOpen) settings?.rebuild() ?: openMenu()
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
            background = Ui.rounded(Color.argb(0xF2, 0x15, 0x19, 0x21), dp(24).toFloat())
            isClickable = true // un appui à côté d'un bouton ne ferme pas le menu
        }
        if (app.safeMode) {
            sheet.add(Ui.text(context, "Mode sans échec : l'affichage a planté plusieurs fois de suite.", 18f, Ui.WARNING), gap = 12)
            sheet.add(Ui.button(context, "Reprendre l'affichage normal", primary = true) { close(); app.leaveSafeMode() }, gap = 16)
        }

        val screens = Ui.row(context)
        screens.add(chip("Défilement", config.pinned.isEmpty(), "") , gap = 10)
        config.screens.forEach { screens.add(chip(it.name, config.pinned == it.id, it.id), gap = 10) }
        sheet.add(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(screens)
        }, gap = 16)

        val controls = Ui.row(context)
        controls.add(Ui.button(context, "‹") { stage.next(-1) }.apply { contentDescription = "Précédent" }, gap = 8)
        controls.add(Ui.button(context, if (stage.paused) "Reprendre" else "Pause") { stage.setPaused(!stage.paused); openMenu() }, gap = 8)
        controls.add(Ui.button(context, "›") { stage.next(1) }.apply { contentDescription = "Suivant" }, gap = 20)
        val brightness = app.schema.groups.first { it.id == "display" }.fields.first { it.key == "brightness" } as Slider
        controls.add(Ui.text(context, "Luminosité", 16f, Ui.FAINT), gap = 4)
        controls.add(
            FieldForm(context, app).bar(brightness, config["display"].int("brightness"), stage::previewBrightness) { value ->
                app.store.update(JSONObject().put("display", JSONObject().put("brightness", value)))
            },
            gap = 16, weight = 1f,
        )
        controls.add(Ui.button(context, "Téléphone") { openSettings("remote") }, gap = 8)
        controls.add(Ui.button(context, "Réglages", primary = true) { openSettings("screens") })
        return sheet.add(controls)
    }

    private fun chip(label: String, selected: Boolean, id: String) = Ui.button(context, label, primary = selected) {
        app.store.update(JSONObject().put("pinned", id))
    }

    private fun dp(value: Int) = Ui.dp(context, value)

    private companion object {
        const val MENU_TIMEOUT_MS = 12_000L
        const val SETTINGS_TIMEOUT_MS = 5 * 60_000L
    }
}
