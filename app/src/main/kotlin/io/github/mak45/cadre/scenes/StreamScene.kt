package io.github.mak45.cadre.scenes

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import android.widget.FrameLayout.LayoutParams.MATCH_PARENT
import android.widget.TextView
import io.github.mak45.cadre.CadreApp
import io.github.mak45.cadre.config.Screen
import io.github.mak45.cadre.config.Url
import io.github.mak45.cadre.engine.Scene
import io.github.mak45.cadre.engine.ScreenType
import io.github.mak45.cadre.stream.StreamPlayer
import io.github.mak45.cadre.ui.Ui

val StreamType = ScreenType(
    id = "stream",
    label = "Flux distant",
    about = "Une page calculée ailleurs (three.js, animations lourdes) ou une caméra : le cadre ne fait qu'afficher les images.",
    icon = "M5 4 L19 4 A2 2 0 0 1 21 6 L21 15 A2 2 0 0 1 19 17 L5 17 A2 2 0 0 1 3 15 L3 6 A2 2 0 0 1 5 4 Z M10.2 7.8 L14.8 10.5 L10.2 13.2 Z M8.5 20.5 L15.5 20.5",
    fields = listOf(
        Url(
            "url", "Adresse du flux", hint = "http://192.168.1.20:8090/flux/horloge-3d",
            help = "Serveur de rendu du dossier « renderer », ou toute caméra IP en MJPEG.",
        ),
    ),
    missing = { _, screen -> if (screen.values.text("url").isEmpty()) "Indique l'adresse du flux dans ses réglages." else null },
    create = ::StreamScene,
)

class StreamScene(context: Context, app: CadreApp, screen: Screen) :
    Scene(context, app, screen), SurfaceHolder.Callback, StreamPlayer.Listener {

    private var imageWidth = 0
    private var imageHeight = 0

    override val view = FrameLayout(context).apply { setBackgroundColor(Color.BLACK) }

    /** Aussi grande que possible aux proportions des images, avec des bandes noires si besoin. */
    override val surface = object : SurfaceView(context) {
        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            val width = MeasureSpec.getSize(widthSpec)
            val height = MeasureSpec.getSize(heightSpec)
            if (imageWidth <= 0 || imageHeight <= 0) return setMeasuredDimension(width, height)
            val scale = minOf(width / imageWidth.toFloat(), height / imageHeight.toFloat())
            setMeasuredDimension(Math.round(imageWidth * scale), Math.round(imageHeight * scale))
        }
    }
    private val status: TextView = Ui.message(context, "Connexion au flux…")
    private val url = screen.values.text("url")
    private var player: StreamPlayer? = null

    override fun start() {
        surface.holder.addCallback(this)
        view.addView(surface, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER))
        view.addView(status)
        val metrics = context.resources.displayMetrics
        player = StreamPlayer(url, metrics.widthPixels, metrics.heightPixels, this).also { it.start() }
    }

    override fun stop() {
        player?.stop()
        player = null
        surface.holder.removeCallback(this)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        player?.setSurface(holder)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        player?.redraw()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        player?.setSurface(null)
    }

    override fun onSize(width: Int, height: Int) = onMain {
        imageWidth = width
        imageHeight = height
        surface.holder.setFixedSize(width, height)
        surface.requestLayout()
    }

    override fun onPlaying() = onMain { status.visibility = View.GONE }

    override fun onProblem(message: String) = onMain {
        status.text = "Flux injoignable, nouvel essai bientôt.\n$url\n$message"
        status.visibility = View.VISIBLE
    }

    private fun onMain(action: () -> Unit) {
        app.main.post { if (player != null) action() }
    }
}
