package io.github.mak45.cadre.scenes

import android.content.Context
import android.graphics.Color
import io.github.mak45.cadre.CadreApp
import io.github.mak45.cadre.clock.CLOCK_FACES
import io.github.mak45.cadre.clock.ClockView
import io.github.mak45.cadre.clock.Look
import io.github.mak45.cadre.config.Choice
import io.github.mak45.cadre.config.Option
import io.github.mak45.cadre.config.Screen
import io.github.mak45.cadre.config.Toggle
import io.github.mak45.cadre.engine.Scene
import io.github.mak45.cadre.engine.ScreenType

private val ACCENTS = listOf(
    Triple("amber", "Ambre", 0xFFFFB454), Triple("white", "Blanc", 0xFFFFFFFF), Triple("mint", "Menthe", 0xFF6EE7B7),
    Triple("sky", "Ciel", 0xFF7CC7FF), Triple("coral", "Corail", 0xFFFF8A7A), Triple("lilac", "Lilas", 0xFFC4B5FD),
)

val ClockType = ScreenType(
    id = "clock",
    label = "Horloge",
    about = "Plusieurs cadrans au choix.",
    fields = listOf(
        Choice("face", "Cadran", CLOCK_FACES.map { Option(it.id, it.label) }, default = "minimal"),
        Choice("accent", "Couleur", ACCENTS.map { Option(it.first, it.second) }, default = "amber"),
        Toggle("showSeconds", "Secondes", false),
        Toggle("date", "Date", true),
    ),
    create = ::ClockScene,
)

class ClockScene(context: Context, app: CadreApp, screen: Screen) : Scene(context, app, screen) {
    override val view: ClockView

    init {
        val accent = ACCENTS.first { it.first == screen.values.text("accent") }.third.toInt()
        val look = Look(accent, screen.values.on("showSeconds"), screen.values.on("date"))
        val face = CLOCK_FACES.first { it.id == screen.values.text("face") }.create(look)
        view = ClockView(context, app.zone, look.seconds, face).apply { setBackgroundColor(Color.BLACK) }
    }

    override fun start() = view.start()
    override fun stop() = view.stop()
}
