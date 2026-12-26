package io.github.mak45.cadre.ui

import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Context
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.Toast
import io.github.mak45.cadre.CadreApp
import io.github.mak45.cadre.config.Choice
import io.github.mak45.cadre.config.Field
import io.github.mak45.cadre.config.Folder
import io.github.mak45.cadre.config.Pin
import io.github.mak45.cadre.config.PlaceField
import io.github.mak45.cadre.config.Slider
import io.github.mak45.cadre.config.Text
import io.github.mak45.cadre.config.Time
import io.github.mak45.cadre.config.Toggle
import io.github.mak45.cadre.config.Url
import io.github.mak45.cadre.config.Values
import io.github.mak45.cadre.ui.Ui.add
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** Fabrique les lignes de réglage de l'écran tactile à partir de leur description. */
class FieldForm(private val context: Context, private val app: CadreApp, private val memory: MenuMemory) {

    /** [save] reçoit la clé et la nouvelle valeur, au format JSON. */
    fun rows(fields: List<Field>, values: Values, save: (key: String, value: Any) -> Unit): View {
        val list = Ui.column(context)
        fields.filter(values::shows).forEach { field -> list.add(row(field, values) { save(field.key, it) }, gap = 8) }
        return list
    }

    private fun row(field: Field, values: Values, save: (Any) -> Unit): View = when (field) {
        is Toggle -> toggle(field, values.on(field.key), save)
        is Slider -> slider(field, values.int(field.key), save)
        is Choice -> {
            val current = field.options.first { it.value == values.text(field.key) }
            when {
                field.isGallery -> shelf(field, current.label, Pieces.gallery(context, memory, field, current.value, save))
                current.color != null -> shelf(field, current.label, Pieces.swatches(context, memory, field, current.value, save))
                else -> line(field, current.label) {
                    pick(field.label, field.options.map { it.label }, field.options.indexOf(current)) { save(field.options[it].value) }
                }
            }
        }
        is Text -> values.text(field.key).let { text -> line(field, text.ifEmpty { "—" }) { type(field, text, field.hint, save = save) } }
        is Url -> values.text(field.key).let { text ->
            line(field, text.ifEmpty { "À remplir" }) {
                type(field, text, field.hint, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI, save)
            }
        }
        is Pin -> values.text(field.key).let { text -> line(field, text) { type(field, text, "", InputType.TYPE_CLASS_NUMBER, save) } }
        is Time -> values.text(field.key).let { text ->
            line(field, text) {
                val minutes = Time.minutes(text) ?: 0
                TimePickerDialog(
                    context, { _, hour, minute -> save("%02d:%02d".format(hour, minute)) }, minutes / 60, minutes % 60, true,
                ).show()
            }
        }
        is Folder -> values.text(field.key).let { text ->
            line(field, text.ifEmpty { "Toute la carte" }) {
                val state = app.photos.state
                val folders = listOf("") + state.index.folderNames(state.root)
                pick(field.label, folders.map { it.ifEmpty { "Toute la carte" } }, folders.indexOf(text)) { save(folders[it]) }
            }
        }
        is PlaceField -> line(field, values.place(field.key).name.ifEmpty { "À choisir" }) { searchPlace(field, save) }
    }

    /** Un choix illustré : le nom et la valeur, puis la rangée d'images ou de couleurs. */
    private fun shelf(field: Field, value: String, shelf: Shelf): View {
        val heading = Ui.row(context).add(Ui.text(context, field.label), weight = 1f).add(Ui.text(context, value, 18f, Ui.ACCENT))
        return Ui.column(context).add(heading, gap = 10).add(shelf).apply {
            setPadding(Ui.dp(context, 20), Ui.dp(context, 14), Ui.dp(context, 20), Ui.dp(context, 14))
            background = Ui.rounded(Ui.CARD, Ui.dp(context, 14).toFloat())
        }
    }

    /** Ligne « nom … valeur » qui ouvre un choix quand on la touche. */
    private fun line(field: Field, value: String, open: () -> Unit): View =
        card(field).add(Ui.text(context, value, 18f, Ui.ACCENT).apply {
            maxWidth = Ui.dp(context, 380)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        }).apply { setOnClickListener { open() } }

    @Suppress("UseSwitchCompatOrMaterialCode") // aucune bibliothèque ajoutée, volontairement
    private fun toggle(field: Toggle, checked: Boolean, save: (Any) -> Unit): View {
        val switch = Switch(context).apply {
            isChecked = checked
            isClickable = false
        }
        return card(field).add(switch).apply {
            setOnClickListener {
                switch.isChecked = !switch.isChecked
                save(switch.isChecked)
            }
        }
    }

    private fun slider(field: Slider, value: Int, save: (Any) -> Unit): View {
        val label = Ui.text(context, "$value ${field.unit}", 18f, Ui.ACCENT)
        label.minWidth = Ui.dp(context, 72)
        val bar = bar(field, value, { label.text = "$it ${field.unit}" }, save)
        return card(field).add(bar, gap = 12, weight = 1f).add(label)
    }

    /** Curseur seul, réutilisé par le menu pour la luminosité. */
    fun bar(field: Slider, value: Int, preview: (Int) -> Unit, save: (Any) -> Unit) = SeekBar(context).apply {
        max = (field.max - field.min) / field.step
        progress = (value - field.min) / field.step
        minimumHeight = Ui.dp(context, 48)
        contentDescription = field.label
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            private fun value(bar: SeekBar) = field.min + bar.progress * field.step
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) = preview(value(bar))
            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = save(value(bar))
        })
    }

    private fun card(field: Field): LinearLayout {
        val names = Ui.column(context).add(Ui.text(context, field.label))
        if (field.help.isNotEmpty()) names.add(Ui.text(context, field.help, 14f, Ui.FAINT))
        return Ui.row(context).apply {
            minimumHeight = Ui.dp(context, 64)
            setPadding(Ui.dp(context, 20), Ui.dp(context, 10), Ui.dp(context, 20), Ui.dp(context, 10))
            background = Ui.pressable(Ui.CARD, Ui.dp(context, 14).toFloat())
        }.add(names, gap = 16, weight = 1f)
    }

    fun pick(title: String, labels: List<String>, selected: Int, done: (Int) -> Unit) {
        AlertDialog.Builder(context).setTitle(title)
            .setSingleChoiceItems(labels.toTypedArray(), selected) { dialog, index ->
                dialog.dismiss()
                done(index)
            }.show()
    }

    private fun type(field: Field, current: String, hint: String, kind: Int = InputType.TYPE_CLASS_TEXT, save: (Any) -> Unit) {
        val input = EditText(context).apply {
            setText(current)
            setSelection(current.length)
            this.hint = hint
            inputType = kind
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        }
        AlertDialog.Builder(context).setTitle(field.label).setView(padded(input))
            .setNegativeButton("Annuler", null)
            .setPositiveButton("OK") { _, _ ->
                val text = input.text.toString()
                if (field.parse(text) != null) save(text) else toast("« $text » n'est pas valide")
            }.show()
    }

    private fun searchPlace(field: Field, save: (Any) -> Unit) {
        val input = EditText(context).apply {
            hint = "Lyon"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        }
        AlertDialog.Builder(context).setTitle(field.label).setView(padded(input))
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Chercher") { _, _ ->
                val query = input.text.toString()
                app.network.execute {
                    val places = try {
                        app.weather.search(query)
                    } catch (_: IOException) {
                        null
                    }
                    app.main.post { showPlaces(query, places, save) }
                }
            }.show()
    }

    private fun showPlaces(query: String, places: JSONArray?, save: (Any) -> Unit) {
        if (places == null) return toast("Le cadre n'a pas accès à Internet")
        if (places.length() == 0) return toast("Aucune ville trouvée pour « $query »")
        val found = List(places.length()) { places.getJSONObject(it) }
        val labels = found.map { place: JSONObject -> "${place.getString("name")} — ${place.getString("details")}" }
        pick("Quelle ville ?", labels, -1) { save(found[it]) }
    }

    private fun padded(input: EditText) = FrameLayout(context).apply {
        setPadding(Ui.dp(context, 24), Ui.dp(context, 8), Ui.dp(context, 24), 0)
        addView(input)
    }

    private fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()
}
