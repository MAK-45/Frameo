package io.github.mak45.cadre.scenes

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import io.github.mak45.cadre.CadreApp
import io.github.mak45.cadre.config.Choice
import io.github.mak45.cadre.config.Folder
import io.github.mak45.cadre.config.Option
import io.github.mak45.cadre.config.Screen
import io.github.mak45.cadre.config.Toggle
import io.github.mak45.cadre.engine.Scene
import io.github.mak45.cadre.engine.ScreenType
import io.github.mak45.cadre.photos.PhotoDecoder
import io.github.mak45.cadre.photos.PhotoIndex
import io.github.mak45.cadre.photos.PhotoView

val PhotosType = ScreenType(
    id = "photos",
    label = "Photos",
    about = "Diaporama de la carte SD.",
    icon = "M5 5 L19 5 A2 2 0 0 1 21 7 L21 17 A2 2 0 0 1 19 19 L5 19 A2 2 0 0 1 3 17 L3 7 A2 2 0 0 1 5 5 Z M3 16 L8.5 10.5 L13.5 15.5 L16 13 L21 18 M15.2 8.8 A1.2 1.2 0 0 1 17.6 8.8 A1.2 1.2 0 0 1 15.2 8.8",
    plays = true,
    fields = listOf(
        Folder("folder", "Dossier", help = "Vide : toute la carte."),
        Choice(
            "interval", "Changer de photo toutes les",
            listOf(
                Option("10", "10 s"), Option("20", "20 s"), Option("30", "30 s"), Option("60", "1 min"),
                Option("300", "5 min"), Option("900", "15 min"), Option("3600", "1 h"),
            ),
            default = "30",
        ),
        Toggle("shuffle", "Ordre aléatoire", true),
        Choice(
            "fit", "Cadrage",
            listOf(
                Option("auto", "Automatique"), Option("cover", "Remplir l'écran"), Option("contain", "Photo entière"),
            ),
            default = "auto",
            help = "Automatique : remplit l'écran, sauf si cela couperait trop la photo.",
        ),
        Toggle("fade", "Fondu entre les photos", true),
    ),
    missing = ::missingPhotos,
    create = ::PhotoScene,
)

private fun missingPhotos(app: CadreApp, screen: Screen): String? {
    val state = app.photos.state
    val folder = screen.values.text("folder")
    return when {
        state.index.hasPhotosIn(state.root, folder) -> null
        !app.photos.isAllowed() -> "L'accès aux photos est refusé. Pour l'accorder : Infos → Réglages d'Android → Applications → Cadre."
        state.scanning -> "Lecture des photos…"
        state.index.size > 0 -> "Aucune photo dans le dossier « $folder »."
        state.index.unreadable > 0 -> "Les photos de la carte sont au format HEIC, illisible ici. Convertis-les en JPEG."
        state.onCard -> "La carte SD ne contient aucune photo."
        else -> "Insère une carte SD avec des photos."
    }
}

/**
 * Diaporama. Deux images à la taille de l'écran suffisent : celle qu'on voit, et la suivante, décodée d'avance.
 * Elles sont échangées à chaque photo, sans nouvelle allocation.
 */
class PhotoScene(context: Context, app: CadreApp, screen: Screen) : Scene(context, app, screen) {
    override val view = PhotoView(context)
    override val showsOverlay get() = true

    /** Photo décodée d'avance. [position] diffère de [wanted] si des photos abîmées ont été sautées. */
    private class Prepared(val wanted: Int, val position: Int, val bitmap: Bitmap)
    private class Progress(val seed: Long, val position: Int)

    private val fit = screen.values.text("fit")
    private val fadeMs = if (screen.values.on("fade")) 900L else 0L
    private val intervalMs = screen.values.int("interval") * 1000L
    private val progress = app.memory[screen.id] as? Progress ?: Progress(SystemClock.elapsedRealtimeNanos(), 0)

    private var index = PhotoIndex.EMPTY
    private var order = IntArray(0)
    private var current = -1
    private var ready: Prepared? = null
    private var spare: Bitmap? = null

    /** Photo à montrer dès que possible, ou null si on prépare seulement la suivante. */
    private var requested: Int? = progress.position
    private var busy = false
    private var paused = false
    private var stopped = false
    private val onLibraryChange = ::reloadOrder
    private val tick = Runnable { goTo(current + 1) }
    private val retry = Runnable { advance() }

    override fun start() {
        view.onSized = ::resize
        app.photos.addListener(onLibraryChange)
        reloadOrder()
    }

    override fun stop() {
        stopped = true
        app.memory[screen.id] = Progress(progress.seed, maxOf(current, 0))
        app.photos.removeListener(onLibraryChange)
        app.main.removeCallbacks(tick)
        app.main.removeCallbacks(retry)
        view.release()
        ready?.bitmap?.recycle()
        spare?.recycle()
        ready = null
        spare = null
    }

    override fun step(direction: Int): Boolean {
        view.finishFade()
        goTo((requested ?: current) + direction)
        return true
    }

    override fun setPaused(paused: Boolean) {
        this.paused = paused
        scheduleNext()
    }

    private fun reloadOrder() {
        val state = app.photos.state
        index = state.index
        order = index.order(state.root, screen.values.text("folder"), screen.values.on("shuffle"), progress.seed)
        ready?.let { spare = it.bitmap }
        ready = null
        if (order.isEmpty()) return // le chef d'orchestre passera à un autre écran
        goTo(if (current >= 0) current else progress.position)
    }

    private fun resize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        ready?.bitmap?.recycle()
        spare?.recycle()
        ready = null
        spare = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        requested = requested ?: current
        advance()
    }

    private fun goTo(position: Int) {
        if (order.isEmpty()) return
        requested = position.mod(order.size)
        advance()
    }

    /** Fait le prochain travail utile : montrer la photo demandée si elle est prête, sinon la décoder. */
    private fun advance() {
        if (busy || stopped || order.isEmpty()) return
        val wanted = requested ?: (current + 1).mod(order.size)
        if (requested == null && wanted == current) return // une seule photo
        val next = ready
        if (next?.wanted == wanted) {
            if (requested != null) display(next)
            return
        }
        if (next != null) {
            spare = next.bitmap
            ready = null
        }
        spare?.let { decode(wanted, it) }
    }

    private fun decode(wanted: Int, target: Bitmap) {
        busy = true
        spare = null
        val photos = index
        val files = order
        val direction = if (files.size > 2 && wanted == (current - 1).mod(files.size)) -1 else 1
        app.disk.execute {
            // Une photo abîmée est sautée ; après plusieurs de suite, la carte a sans doute été retirée.
            val found = (0 until minOf(files.size, MAX_SKIPS)).map { (wanted + it * direction).mod(files.size) }
                .firstOrNull { PhotoDecoder.decodeInto(photos.file(files[it]), fit, target) }
            app.main.post { onDecoded(files, wanted, found, target) }
        }
    }

    private fun onDecoded(files: IntArray, wanted: Int, found: Int?, target: Bitmap) {
        busy = false
        if (stopped || target.width != view.width || target.height != view.height) {
            target.recycle() // l'écran a changé ou tourné pendant le décodage
        } else if (files !== order) {
            spare = target // la carte a été changée entre-temps
        } else if (found == null) {
            spare = target
            requested = (wanted + MAX_SKIPS).mod(files.size)
            app.main.postDelayed(retry, RETRY_MS)
            return
        } else {
            ready = Prepared(wanted, found, target)
        }
        advance()
    }

    private fun display(next: Prepared) {
        busy = true
        ready = null
        requested = null
        current = next.position
        view.show(next.bitmap, fadeMs) { old ->
            busy = false
            when {
                stopped -> old?.recycle()
                old != null && old.width == view.width && old.height == view.height -> spare = old
                else -> {
                    old?.recycle()
                    spare = spare ?: Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                }
            }
            scheduleNext()
            advance()
        }
    }

    private fun scheduleNext() {
        app.main.removeCallbacks(tick)
        if (!paused && !stopped && order.size > 1) app.main.postDelayed(tick, intervalMs)
    }

    private companion object {
        const val MAX_SKIPS = 20
        const val RETRY_MS = 5_000L
    }
}
