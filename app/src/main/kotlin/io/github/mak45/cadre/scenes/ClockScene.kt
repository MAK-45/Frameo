package io.github.mak45.cadre.scenes

import android.content.Context
import android.graphics.Color
import android.util.Log
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import io.github.mak45.cadre.CadreApp
import io.github.mak45.cadre.clock.CLOCK_FACES
import io.github.mak45.cadre.clock.ClockFace
import io.github.mak45.cadre.clock.ClockView
import io.github.mak45.cadre.clock.FaceChoice
import io.github.mak45.cadre.clock.Look
import io.github.mak45.cadre.clock.MinimalFace
import io.github.mak45.cadre.clock.SolidFace
import io.github.mak45.cadre.clock.SolidView
import io.github.mak45.cadre.config.Choice
import io.github.mak45.cadre.config.Option
import io.github.mak45.cadre.config.Screen
import io.github.mak45.cadre.config.Toggle
import io.github.mak45.cadre.engine.Scene
import io.github.mak45.cadre.engine.ScreenType

private val ACCENTS = listOf(
    Option("amber", "Ambre", color = Color.rgb(0xFF, 0xB4, 0x54)), Option("ember", "Braise", color = Color.rgb(0xFF, 0x6A, 0x3D)),
    Option("coral", "Corail", color = Color.rgb(0xFF, 0x8A, 0x7A)), Option("pink", "Rose", color = Color.rgb(0xFF, 0x8F, 0xC7)),
    Option("lilac", "Lilas", color = Color.rgb(0xC4, 0xB5, 0xFD)), Option("sky", "Ciel", color = Color.rgb(0x7C, 0xC7, 0xFF)),
    Option("mint", "Menthe", color = Color.rgb(0x6E, 0xE7, 0xB7)), Option("white", "Blanc", color = Color.WHITE),
)

private fun facesWith(ability: (FaceChoice) -> Boolean) = CLOCK_FACES.filter(ability).map { it.id }

val ClockType = ScreenType(
    id = "clock",
    label = "Horloge",
    about = "Des cadrans plats ou en relief, dessinés par le cadre lui-même.",
    icon = "M12 3 A9 9 0 0 1 12 21 A9 9 0 0 1 12 3 Z M12 7 L12 12 L15.5 14",
    fields = listOf(
        Choice("face", "Cadran", CLOCK_FACES.map { Option(it.id, it.label, it.image) }, default = "minimal"),
        Choice("accent", "Couleur", ACCENTS, default = "amber"),
        Choice("mood", "Ambiance", listOf(Option("dark", "Sombre"), Option("light", "Claire")), default = "dark")
            .onlyIf("face", facesWith { it.hasMoods }),
        Choice(
            "motion", "Mouvement",
            listOf(Option("change", "Chaque minute"), Option("always", "En continu")),
            default = "change",
            help = "En continu, la vue tourne doucement sans s'arrêter : le cadre travaille plus et chauffe un peu.",
        ).onlyIf("face", facesWith { it.isSolid }),
        Toggle(
            "lively", "Animation continue", true,
            help = "La neige tombe, les ampoules scintillent. Éteinte, l'horloge ne bouge qu'à chaque minute et le cadre se repose.",
        ).onlyIf("face", facesWith { it.isLively }),
        Toggle("showSeconds", "Secondes", false).onlyIf("face", facesWith { it.hasSeconds }),
        Toggle("date", "Date", true),
    ),
    create = ::ClockScene,
)

/** Une horloge. Les cadrans en relief sont dessinés par la puce graphique, sur une surface à part. */
class ClockScene(context: Context, app: CadreApp, screen: Screen) : Scene(context, app, screen), SolidView.Listener {
    override val view = FrameLayout(context).apply { setBackgroundColor(Color.BLACK) }
    override var surface: SurfaceView? = null
        private set

    private val look = Look(
        accent = ACCENTS.first { it.value == screen.values.text("accent") }.color!!,
        seconds = screen.values.on("showSeconds"),
        date = screen.values.on("date"),
        bright = screen.values.text("mood") == "light",
        floating = screen.values.text("motion") == "always",
        lively = screen.values.on("lively"),
    )
    private val face = CLOCK_FACES.first { it.id == screen.values.text("face") }.create(look)
    private val cover = View(context).apply { setBackgroundColor(Color.BLACK) }
    private var flat: ClockView? = null

    override fun start() {
        when (face) {
            is ClockFace -> showFlat(face)
            is SolidFace -> {
                surface = SolidView(context, app.zone, look.seconds, face, app.governor, this).also(view::addView)
                view.addView(cover)
            }
        }
    }

    override fun stop() {
        cover.animate().cancel()
        flat?.stop()
        view.removeAllViews() // la surface disparaît, et son thread de dessin avec elle
        surface = null
    }

    override fun onReady() {
        cover.animate().alpha(0f).setDuration(FADE_MS).withEndAction { cover.visibility = View.GONE }
    }

    override fun onFailure(error: RuntimeException) {
        Log.w("Cadre", "horloge 3D impossible, on passe à une horloge plate", error)
        stop()
        showFlat(MinimalFace(look))
    }

    private fun showFlat(face: ClockFace) {
        flat = ClockView(context, app.zone, look.seconds, face).also {
            view.addView(it)
            it.start()
        }
    }

    private companion object {
        const val FADE_MS = 350L
    }
}
