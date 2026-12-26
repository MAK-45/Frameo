package io.github.mak45.cadre.clock

import android.content.Context
import android.graphics.PixelFormat
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import io.github.mak45.cadre.gl.Egl
import io.github.mak45.cadre.shape.FrameGovernor
import io.github.mak45.cadre.shape.Motion
import java.util.TimeZone

/**
 * Affiche un cadran en relief. Un thread à part dessine sur une surface à part : le reste de l'appli ne l'attend jamais.
 *
 * Une image n'est calculée que si quelque chose bouge. Le reste du temps, ce thread dort et la puce graphique aussi.
 */
class SolidView(
    context: Context, private val zone: TimeZone, private val everySecond: Boolean, private val face: SolidFace,
    private val governor: FrameGovernor, private val listener: Listener,
) : SurfaceView(context), SurfaceHolder.Callback {

    /** Appelés sur le thread principal. */
    interface Listener {
        /** La première image est à l'écran. */
        fun onReady()

        /** Ce cadre n'arrive pas à dessiner en relief. Plus rien ne sera dessiné. */
        fun onFailure(error: RuntimeException)
    }

    private var painter: Painter? = null

    init {
        holder.setFormat(PixelFormat.RGBX_8888)
        holder.addCallback(this)
    }

    /** L'écran agrandit lui-même une image plus petite, sans rien coûter à la puce graphique. */
    private fun applyScale() {
        if (governor.scale < 1f && width > 0) {
            holder.setFixedSize(Math.round(width * governor.scale), Math.round(height * governor.scale))
        }
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        applyScale()
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        val current = painter ?: Painter().also { painter = it }
        current.resize(holder.surface, width, height)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        painter?.finish()
        painter = null
    }

    /** Vit aussi longtemps que la surface. Tout ce qui est privé ici n'est utilisé que sur son thread. */
    private inner class Painter : Choreographer.FrameCallback {
        private val thread = HandlerThread("horloge-3d", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
        private val handler = Handler(thread.looper)
        private val clock = ClockReader(zone)
        private var egl: Egl? = null

        /** Moment de l'image précédente, ou 0 si l'horloge était au repos. */
        private var previous = 0L

        private val tick = Runnable {
            guarded {
                face.show(clock.read(), now = false)
                wake()
                scheduleTick()
            }
        }

        fun resize(surface: Surface, width: Int, height: Int) {
            handler.post {
                guarded {
                    val started = egl
                    val screen = started ?: Egl().also { egl = it }
                    screen.attach(surface)
                    if (started == null) face.create()
                    GLES20.glViewport(0, 0, width, height)
                    face.resize(width, height)
                    if (started == null) face.show(clock.read(), now = true)
                    face.draw()
                    screen.show()
                    if (started == null) {
                        post { listener.onReady() }
                        scheduleTick()
                    }
                    wake()
                }
            }
        }

        /** Rend la mémoire graphique, et attend que ce soit fait : la surface disparaît juste après. */
        fun finish() {
            handler.removeCallbacksAndMessages(null)
            handler.post(::release)
            thread.quitSafely()
            thread.join()
        }

        override fun doFrame(now: Long) = guarded {
            val elapsed = if (previous == 0L) 0f else (now - previous) / 1e9f
            val motion = face.animate(elapsed)
            // Juste après l'allumage, Android occupe tout le processeur : cela ne dit rien de la puce graphique.
            if (previous != 0L && now > STARTUP_NS && governor.record(elapsed * 1000)) post { applyScale() }
            face.draw()
            egl?.show()
            previous = now
            when (motion) {
                Motion.FAST -> Choreographer.getInstance().postFrameCallback(this)
                // Une image sur deux : on passe la prochaine, sans s'y réveiller.
                Motion.SLOW -> Choreographer.getInstance().postFrameCallbackDelayed(this, SKIP_MS)
                Motion.NONE -> previous = 0L
            }
        }

        /** Demande une image, une seule : sans le retrait, chaque seconde en ajouterait une de plus à calculer. */
        private fun wake() {
            Choreographer.getInstance().removeFrameCallback(this)
            Choreographer.getInstance().postFrameCallback(this)
        }

        private fun scheduleTick() {
            handler.removeCallbacks(tick)
            handler.postDelayed(tick, clock.untilNext(everySecond))
        }

        /** Une puce graphique capricieuse ne doit pas faire tomber l'appli : on s'arrête, et la scène prend le relais. */
        private inline fun guarded(work: () -> Unit) {
            try {
                work()
            } catch (error: RuntimeException) {
                handler.removeCallbacksAndMessages(null)
                Choreographer.getInstance().removeFrameCallback(this)
                release()
                post { listener.onFailure(error) }
            }
        }

        private fun release() {
            egl?.release()
            egl = null
        }
    }

    private companion object {
        const val SKIP_MS = 20L
        const val STARTUP_NS = 120_000_000_000L
    }
}
