package io.github.mak45.cadre

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
import android.widget.TextView
import io.github.mak45.cadre.config.Config as Settings
import io.github.mak45.cadre.engine.Stage
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Ce que partagent les tests de l'appli entière : l'ouvrir, laisser passer le temps, toucher l'écran. Aucun n'utilise Internet.
 *
 * `instrumentedPackages` : sans lui, `System.currentTimeMillis()` donnerait l'heure réelle et non l'heure simulée.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [27], qualifiers = "w1280dp-h800dp-land-mdpi", instrumentedPackages = ["io.github.mak45.cadre"])
abstract class FrameTest {
    protected val app get() = RuntimeEnvironment.getApplication() as CadreApp
    protected val stage: Stage get() = app.remote.display!!
    protected val window: Window get() = controller!!.get().window
    protected var controller: ActivityController<MainActivity>? = null

    @After
    fun closeFrame() {
        controller?.pause()?.stop()?.destroy()
        configure("""{"remote":{"enabled":false}}""")
        app.network.submit {}.get()
        assertEquals("aucune erreur, même sur un thread secondaire", "", crashReport())
    }

    protected fun open() {
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        settle(2_000)
    }

    protected fun configure(json: String): Settings = app.store.update(JSONObject(json))

    /** Laisse passer [ms] sur le thread principal, en attendant les travaux de fond. */
    protected fun settle(ms: Long) {
        val steps = maxOf(4, ms / 5_000)
        for (i in 1..steps) {
            app.network.submit {}.get()
            app.disk.submit {}.get()
            shadowOf(Looper.getMainLooper()).idleFor(ms / steps, TimeUnit.MILLISECONDS)
        }
        app.network.submit {}.get() // une demande vient peut-être de partir
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Un doigt au milieu de l'écran. */
    protected fun tap() {
        val time = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            stage.dispatchTouchEvent(MotionEvent.obtain(time, time + 40, action, stage.width / 2f, stage.height / 2f, 0))
        }
        settle(400)
    }

    protected fun press(label: String) {
        labelled(label)!!.performClick()
        settle(1_000)
    }

    /** Ce qu'on toucherait pour [label] : le bouton lui-même, ou la ligne qui porte ce texte. */
    protected fun labelled(label: String) =
        find(stage.panels) { it.isClickable && (it.contentDescription == label || (it as? TextView)?.text == label) }
            ?: find(stage.panels) { it.isClickable && it != stage.panels.getChildAt(0) && find(it) { text -> (text as? TextView)?.text == label } != null }

    protected fun find(view: View, matches: (View) -> Boolean): View? = when {
        matches(view) -> view
        view is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it), matches) }
        else -> null
    }

    protected fun keepsScreenOn() = window.attributes.flags and FLAG_KEEP_SCREEN_ON != 0

    protected fun crashFile() = File(app.filesDir, "derniere-erreur.txt")
    protected fun crashReport() = crashFile().let { if (it.exists()) it.readText() else "" }
}
