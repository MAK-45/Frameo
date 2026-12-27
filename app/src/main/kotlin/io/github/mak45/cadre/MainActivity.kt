package io.github.mak45.cadre

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import io.github.mak45.cadre.engine.Stage
import io.github.mak45.cadre.system.ReturnButton
import io.github.mak45.cadre.system.ScreenPower

/** Seule fenêtre de l'appli, et écran d'accueil du cadre. Tout se passe dans [Stage]. */
class MainActivity : Activity() {
    private lateinit var stage: Stage

    private val app get() = application as CadreApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ScreenPower.showOverLockScreen(this)
        stage = Stage(this, app)
        setContentView(stage)
        app.remote.display = stage
        if (!app.photos.isAllowed()) requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), 1)
    }

    override fun onStart() {
        super.onStart()
        ReturnButton.hide(this)
        app.updater.onReturn()
        stage.start()
    }

    override fun onStop() {
        stage.stop()
        super.onStop()
    }

    override fun onDestroy() {
        if (app.remote.display === stage) app.remote.display = null
        super.onDestroy()
    }

    /** Appui sur « Accueil » alors qu'on y est déjà : on referme les menus. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        stage.panels.close()
    }

    /** Un écran d'accueil ne se ferme pas : « Retour » referme seulement le menu ouvert. */
    @Deprecated("Seule méthode disponible sur Android 6 à 12")
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() = stage.panels.back()

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) =
        app.photos.rescan()

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    @Suppress("DEPRECATION") // la nouvelle méthode n'existe qu'à partir d'Android 11
    private fun hideSystemBars() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
    }

    companion object {
        /** Ramène l'appli devant, quel que soit l'écran affiché. */
        fun open(context: Context) =
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
