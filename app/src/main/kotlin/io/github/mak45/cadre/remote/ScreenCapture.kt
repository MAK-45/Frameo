package io.github.mak45.cadre.remote

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import io.github.mak45.cadre.engine.Stage
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Petite capture de ce que montre le cadre, pour l'aperçu sur le téléphone. */
internal object ScreenCapture {
    private const val WIDTH = 480
    private const val QUALITY = 70

    /** À appeler hors du thread principal. Renvoie null si l'écran est éteint ou ne répond pas. */
    fun jpeg(stage: Stage): ByteArray? {
        val main = Handler(Looper.getMainLooper())
        val done = CountDownLatch(1)
        var image: Bitmap? = null
        main.post {
            if (stage.width <= 0 || !stage.isShown) {
                done.countDown()
                return@post
            }
            // Une vidéo ou un flux vit sur une surface à part, invisible dans la capture de la fenêtre.
            val video = stage.surface?.takeIf { it.holder.surface?.isValid == true && it.width > 0 }
            val source = video ?: stage
            val target = Bitmap.createBitmap(WIDTH, WIDTH * source.height / source.width, Bitmap.Config.ARGB_8888)
            copy(stage, video, target, main) { ok ->
                if (ok) image = target
                done.countDown()
            }
        }
        if (!done.await(2, TimeUnit.SECONDS)) return null
        val captured = image ?: return null
        return ByteArrayOutputStream().use {
            captured.compress(Bitmap.CompressFormat.JPEG, QUALITY, it)
            captured.recycle()
            it.toByteArray()
        }
    }

    private fun copy(stage: Stage, video: SurfaceView?, target: Bitmap, main: Handler, done: (Boolean) -> Unit) {
        val onResult = PixelCopy.OnPixelCopyFinishedListener { done(it == PixelCopy.SUCCESS) }
        try {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && video != null ->
                    PixelCopy.request(video, target, onResult, main)
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ->
                    PixelCopy.request((stage.context as Activity).window, target, onResult, main)
                else -> {
                    val canvas = Canvas(target)
                    canvas.scale(target.width / stage.width.toFloat(), target.height / stage.height.toFloat())
                    stage.draw(canvas)
                    done(true)
                }
            }
        } catch (_: IllegalArgumentException) {
            done(false) // la fenêtre vient de disparaître
        }
    }
}
