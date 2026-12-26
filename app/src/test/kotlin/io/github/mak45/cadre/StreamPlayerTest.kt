package io.github.mak45.cadre

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.view.Surface
import android.view.SurfaceHolder
import io.github.mak45.cadre.stream.StreamPlayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.util.Collections
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.abs

/** Le lecteur de flux, avec un vrai serveur et le vrai décodeur d'images d'Android. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [27])
class StreamPlayerTest {
    private val crashes = Collections.synchronizedList(ArrayList<Throwable>())
    private val sizes = Collections.synchronizedList(ArrayList<String>())
    private val problems = Collections.synchronizedList(ArrayList<String>())
    private val drawn = SynchronousQueue<Int>()

    private val listener = object : StreamPlayer.Listener {
        override fun onSize(width: Int, height: Int) { sizes += "$width×$height" }
        override fun onPlaying() = Unit
        override fun onProblem(message: String) { problems += message }
    }

    @Test
    fun `les images se suivent, malgre une image abimee et un changement de taille`() = play(
        listOf(
            jpeg(320, 200, Color.RED), jpeg(320, 200, Color.GREEN),
            jpeg(320, 200, Color.RED).copyOf(200), "pas une image".toByteArray(),
            jpeg(320, 200, Color.BLUE), jpeg(640, 400, Color.WHITE), jpeg(160, 100, Color.GREEN),
        ),
    ) { player ->
        expect(Color.RED)
        expect(Color.GREEN)
        expect(Color.BLUE)
        expect(Color.WHITE)
        expect(Color.GREEN)
        player.redraw()
        expect(Color.GREEN)
        assertEquals(listOf("320×200", "640×400", "160×100"), sizes)
    }

    @Test
    fun `une image bien plus grande que l'ecran est reduite des le decodage`() = play(
        listOf(jpeg(5120, 3200, Color.RED), jpeg(5120, 3200, Color.GREEN), jpeg(1920, 1080, Color.BLUE)),
    ) {
        expect(Color.RED)
        expect(Color.GREEN)
        expect(Color.BLUE)
        assertEquals(listOf("1280×800", "1920×1080"), sizes)
    }

    /** Envoie [images] une par une : la suivante part quand la précédente a été dessinée, ou refusée. */
    private fun play(images: List<ByteArray>, check: (StreamPlayer) -> Unit) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, error -> crashes += error }
        ServerSocket(0).use { server ->
            thread(isDaemon = true) {
                val output = server.accept().getOutputStream()
                output.write("HTTP/1.1 200 OK\r\nContent-Type: multipart/x-mixed-replace; boundary=image\r\n\r\n".toByteArray())
                for (image in images) {
                    output.write("--image\r\nContent-Type: image/jpeg\r\nContent-Length: ${image.size}\r\n\r\n".toByteArray())
                    output.write(image)
                    output.write("\r\n".toByteArray())
                    output.flush()
                    Thread.sleep(400)
                }
                Thread.sleep(10_000)
            }
            val player = StreamPlayer("http://127.0.0.1:${server.localPort}/", 1280, 800, listener)
            player.setSurface(FakeSurface())
            player.start()
            try {
                check(player)
            } finally {
                player.stop()
                Thread.setDefaultUncaughtExceptionHandler(previous)
            }
        }
        assertEquals("aucun thread n'a planté", emptyList<Throwable>(), crashes)
        assertEquals(emptyList<String>(), problems)
    }

    private fun expect(color: Int) {
        val actual = drawn.poll(8, TimeUnit.SECONDS) ?: throw AssertionError("aucune image reçue ; plantages : $crashes")
        val close = listOf(Color::red, Color::green, Color::blue).all { abs(it(actual) - it(color)) < 12 }
        assertTrue("attendu %08X, obtenu %08X".format(color, actual), close)
    }

    private fun jpeg(width: Int, height: Int, color: Int): ByteArray {
        val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        return ByteArrayOutputStream().also { image.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }

    /** Surface de 1280 × 800 qui transmet la couleur de son centre à chaque image dessinée. */
    private inner class FakeSurface : SurfaceHolder {
        private val image = Bitmap.createBitmap(1280, 800, Bitmap.Config.ARGB_8888)

        override fun lockCanvas() = Canvas(image)
        override fun unlockCanvasAndPost(canvas: Canvas) {
            drawn.offer(image.getPixel(640, 400), 5, TimeUnit.SECONDS)
        }

        override fun lockCanvas(dirty: Rect?) = lockCanvas()
        override fun addCallback(callback: SurfaceHolder.Callback?) = Unit
        override fun removeCallback(callback: SurfaceHolder.Callback?) = Unit
        override fun isCreating() = false
        @Deprecated("Imposé par l'interface") override fun setType(type: Int) = Unit
        override fun setFixedSize(width: Int, height: Int) = Unit
        override fun setSizeFromLayout() = Unit
        override fun setFormat(format: Int) = Unit
        override fun setKeepScreenOn(screenOn: Boolean) = Unit
        override fun getSurfaceFrame() = Rect(0, 0, 1280, 800)
        override fun getSurface(): Surface? = null
    }
}
