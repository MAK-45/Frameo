package io.github.mak45.cadre.scenes

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import io.github.mak45.cadre.CadreApp
import io.github.mak45.cadre.config.Choice
import io.github.mak45.cadre.config.Option
import io.github.mak45.cadre.config.Screen
import io.github.mak45.cadre.config.Slider
import io.github.mak45.cadre.config.Toggle
import io.github.mak45.cadre.config.Url
import io.github.mak45.cadre.engine.Scene
import io.github.mak45.cadre.engine.ScreenType
import io.github.mak45.cadre.ui.Ui

val WebType = ScreenType(
    id = "web",
    label = "Page web",
    about = "Une page affichée par le cadre lui-même. Pour les pages légères : domotique, agenda, tableau de bord…",
    icon = "M12 3 A9 9 0 0 1 12 21 A9 9 0 0 1 12 3 Z M12 3 C15.6 6.6 15.6 17.4 12 21 C8.4 17.4 8.4 6.6 12 3 Z M3.4 9.5 L20.6 9.5 M3.4 14.5 L20.6 14.5",
    fields = listOf(
        Url("url", "Adresse", hint = "http://192.168.1.20:3000"),
        Slider("zoom", "Zoom", 50, 200, 10, "%", 100),
        Choice(
            "reload", "Recharger",
            listOf(
                Option("0", "Jamais"), Option("5", "Toutes les 5 min"), Option("15", "Tous les quarts d'heure"),
                Option("60", "Toutes les heures"),
            ),
            default = "60",
        ),
        Toggle(
            "touch", "Page tactile", false,
            help = "Les touches vont à la page. Le menu du cadre s'ouvre alors en glissant depuis un bord.",
        ),
    ),
    missing = { _, screen -> if (screen.values.text("url").isEmpty()) "Indique l'adresse de la page dans ses réglages." else null },
    create = ::WebScene,
)

/** Page web affichée par le navigateur intégré d'Android. Il pèse lourd : il est détruit dès qu'on change d'écran. */
class WebScene(context: Context, app: CadreApp, screen: Screen) : Scene(context, app, screen) {
    override val view = FrameLayout(context)
    override val interactive = screen.values.on("touch")

    private val url = screen.values.text("url")
    private val reloadMs = screen.values.int("reload") * 60_000L
    private var web: WebView? = null
    private var failures = 0
    private val open = Runnable { open() }
    private val reload = Runnable { load() }

    override fun start() = open()

    override fun stop() {
        app.main.removeCallbacks(open)
        app.main.removeCallbacks(reload)
        close()
    }

    @SuppressLint("SetJavaScriptEnabled") // c'est le but : l'utilisateur choisit lui-même la page
    private fun open() {
        close()
        val browser = WebView(context)
        browser.setBackgroundColor(Color.BLACK)
        browser.isVerticalScrollBarEnabled = false
        browser.isHorizontalScrollBarEnabled = false
        browser.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            allowFileAccess = false
            allowContentAccess = false
        }
        browser.setInitialScale((screen.values.int("zoom") * context.resources.displayMetrics.density).toInt())
        browser.webViewClient = Client()
        view.addView(browser, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        web = browser
        load()
    }

    private fun load() {
        web?.loadUrl(url)
        schedule(reload, reloadMs)
    }

    private fun close() {
        view.removeAllViews()
        web?.stopLoading()
        web?.destroy()
        web = null
    }

    private fun fail(message: String) {
        failures++
        close()
        view.addView(Ui.message(context, message))
        schedule(open, minOf(FIRST_RETRY_MS shl (failures - 1).coerceAtMost(5), LAST_RETRY_MS))
    }

    private fun schedule(action: Runnable, delay: Long) {
        app.main.removeCallbacks(action)
        if (delay > 0) app.main.postDelayed(action, delay)
    }

    private inner class Client : WebViewClient() {
        private var failed = false

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame || failed) return
            failed = true
            // Reporté : détruire la page depuis son propre rappel fait planter d'anciennes versions du navigateur.
            app.main.post { if (view === web) fail("Page injoignable, nouvel essai bientôt.\n$url\n${error.description}") }
        }

        override fun onPageFinished(view: WebView, url: String) {
            if (!failed) failures = 0
        }

        /** Android a tué la page faute de mémoire. Sans cette méthode, il tuerait aussi l'appli. */
        @TargetApi(Build.VERSION_CODES.O)
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (view === web) {
                fail("La page demande trop de mémoire pour ce cadre.\nEssaie plutôt un écran « Flux distant ».")
            } else {
                view.destroy()
            }
            return true
        }
    }

    private companion object {
        const val FIRST_RETRY_MS = 5_000L
        const val LAST_RETRY_MS = 120_000L
    }
}
