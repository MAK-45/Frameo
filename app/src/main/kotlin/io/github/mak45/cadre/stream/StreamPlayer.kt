package io.github.mak45.cadre.stream

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Rect
import android.os.Process
import android.view.SurfaceHolder
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Lit un flux d'images et l'affiche : un thread reçoit, un thread dessine.
 *
 * Aucune mémoire n'est allouée par image : les trois tampons compressés et l'image décodée sont réutilisés.
 * Tous les rappels arrivent sur ces threads, pas sur le thread principal.
 */
class StreamPlayer(
    private val url: String,
    private val maxWidth: Int,
    private val maxHeight: Int,
    private val listener: Listener,
) {
    interface Listener {
        /** La taille des images est connue, ou vient de changer. */
        fun onSize(width: Int, height: Int)

        /** Première image reçue après une connexion. */
        fun onPlaying()

        /** Connexion perdue ou impossible ; un nouvel essai est déjà prévu. */
        fun onProblem(message: String)
    }

    private val frames = LatestFrame()
    private val surfaceLock = Any()
    private var surface: SurfaceHolder? = null
    private val receiver = Thread(::receive, "flux-reception")
    private val painter = Thread(::paint, "flux-affichage")

    @Volatile
    private var stopped = false

    @Volatile
    private var connection: HttpURLConnection? = null

    fun start() {
        receiver.start()
        painter.start()
    }

    fun stop() {
        stopped = true
        setSurface(null)
        frames.close()
        receiver.interrupt()
        // Fermer une connexion touche au réseau : interdit sur le thread principal.
        Thread({ connection?.disconnect() }, "flux-fermeture").start()
    }

    /** À appeler avec null avant que la surface disparaisse : attend la fin du dessin en cours. */
    fun setSurface(holder: SurfaceHolder?) = synchronized(surfaceLock) { surface = holder }

    /** Affiche à nouveau la dernière image : la surface a changé, et une page immobile n'en renverra pas de sitôt. */
    fun redraw() = frames.repeat()

    private fun receive() {
        var failures = 0
        while (!stopped) {
            try {
                val opened = URL(url).openConnection() as HttpURLConnection
                connection = opened
                opened.connectTimeout = CONNECT_TIMEOUT_MS
                opened.readTimeout = READ_TIMEOUT_MS
                if (opened.responseCode != 200) throw IOException("le serveur répond ${opened.responseCode}")
                val reader = MjpegReader(opened.inputStream)
                while (!stopped) {
                    reader.next(frames.writable)
                    frames.publish()
                    if (failures >= 0) listener.onPlaying()
                    failures = -1
                }
            } catch (error: IOException) {
                if (stopped) return
                failures = maxOf(failures, 0) + 1
                listener.onProblem(error.message ?: "connexion perdue")
            } finally {
                connection?.disconnect()
            }
            try {
                Thread.sleep(minOf(1_000L shl failures.coerceAtMost(5), MAX_RETRY_MS))
            } catch (_: InterruptedException) {
                return
            }
        }
    }

    private fun paint() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
        val options = BitmapFactory.Options().apply { inMutable = true }
        val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
        val target = Rect()
        var image: Bitmap? = null
        var width = 0
        var height = 0
        while (true) {
            val frame = frames.take() ?: break
            val decoded = decode(frame, options, image) ?: continue
            if (decoded !== image) image?.recycle()
            image = decoded
            if (decoded.width != width || decoded.height != height) {
                width = decoded.width
                height = decoded.height
                listener.onSize(width, height)
            }
            synchronized(surfaceLock) {
                val holder = surface ?: return@synchronized
                // La surface a la taille des images : copie directe, l'agrandissement est fait par le matériel.
                val canvas = holder.lockCanvas() ?: return@synchronized
                target.set(0, 0, canvas.width, canvas.height)
                canvas.drawBitmap(decoded, null, target, smooth)
                holder.unlockCanvasAndPost(canvas)
            }
        }
        image?.recycle()
    }

    /** Décode [frame] dans la mémoire de [reuse], si elle suffit. Renvoie null si l'image est abîmée. */
    private fun decode(frame: JpegFrame, options: BitmapFactory.Options, reuse: Bitmap?): Bitmap? {
        // Les réglages de l'image précédente feraient échouer la lecture de la taille, ou la fausseraient.
        options.inBitmap = null
        options.inSampleSize = 1
        options.inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(frame.bytes, 0, frame.length, options)
        options.inJustDecodeBounds = false
        val width = options.outWidth
        val height = options.outHeight
        if (width <= 0 || height <= 0) return null
        var sample = 1
        while (width / (sample * 2) >= maxWidth && height / (sample * 2) >= maxHeight) sample *= 2
        options.inSampleSize = sample
        options.inBitmap = reuse
        return try {
            BitmapFactory.decodeByteArray(frame.bytes, 0, frame.length, options)
        } catch (_: IllegalArgumentException) {
            options.inBitmap = null // plus grande que la précédente, ou abîmée
            BitmapFactory.decodeByteArray(frame.bytes, 0, frame.length, options)
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 8_000

        /** Une page immobile n'envoie pas d'image : le serveur de rendu en renvoie une toutes les 10 s au plus. */
        const val READ_TIMEOUT_MS = 30_000
        const val MAX_RETRY_MS = 30_000L
    }
}
