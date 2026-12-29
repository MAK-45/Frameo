package io.github.mak45.cadre.net

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.content.Context
import android.net.http.SslError
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONArray
import org.json.JSONException
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import java.security.cert.CertificateExpiredException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/**
 * Le navigateur intégré, sans rien à l'écran, pour les sites qu'Android ne sait plus joindre : il a son propre chiffrement, plus
 * récent que celui d'Android, qui date du cadre. Avant Android 10, ce dernier s'arrête à TLS 1.2, que des sites refusent.
 *
 * Il ouvre l'adresse sous son vrai nom, comme si on la lui tapait, et l'appli lit le texte de la page.
 *
 * Il prend une centaine de Mo. Rien n'est créé avant la première demande, et [close] rend tout. Sauf [get], tout s'appelle sur le
 * thread principal.
 */
open class Browser(private val context: Context, private val main: Handler) {
    private class Request(val url: String, val headers: Map<String, String>, val limit: Int) {
        /** De quoi rendre la réponse, ou l'erreur. Appelé par le thread qui l'attend : le texte est long à décoder. */
        val result = ArrayBlockingQueue<() -> Reply?>(1)
    }

    /** Vrai s'il occupe déjà la mémoire : autant s'en servir. */
    @Volatile
    open var isRunning = false
        protected set

    internal var web: WebView? = null
        private set
    private var isOpen = false

    /** La demande en cours, ou null. Ce que le navigateur dit ensuite de la précédente est ignoré. */
    private var request: Request? = null

    /** Permet les demandes, sans encore rien créer. */
    open fun open() {
        isOpen = true
    }

    open fun close() {
        isOpen = false
        discard()
    }

    /**
     * Demande [url] et attend la réponse, d'au plus [limit] caractères : à appeler hors du thread principal. Null si [close] est
     * passé par là entre-temps.
     *
     * @throws IOException les mêmes que celles d'Android, pour qu'on les traite de la même façon.
     */
    open fun get(url: String, headers: Map<String, String>, limit: Int): Reply? {
        val request = Request(url, headers, limit)
        main.post { ask(request) }
        val result = request.result.poll(TIMEOUT_S, TimeUnit.SECONDS)
        if (result == null) main.post(::discard) // il ne répond plus : la prochaine demande en prendra un neuf
        return (result ?: throw SocketTimeoutException())()
    }

    private fun ask(request: Request) {
        this.request = request
        if (!isOpen) return finish { null }
        val web = web ?: try {
            create()
        } catch (error: RuntimeException) { // cet Android n'en a pas
            return finish { throw IOException(error) }
        }
        web.loadUrl(request.url, request.headers)
    }

    @SuppressLint("SetJavaScriptEnabled") // pour READ : rien d'autre que l'adresse demandée n'est jamais chargé
    private fun create() = WebView(context).also {
        it.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            cacheMode = WebSettings.LOAD_NO_CACHE
        }
        it.webViewClient = Client()
        it.webChromeClient = Hider()
        web = it
        isRunning = true
    }

    private fun discard() {
        finish { null }
        web?.stopLoading()
        web?.destroy()
        web = null
        isRunning = false
    }

    private fun finish(result: () -> Reply?) {
        request?.result?.offer(result)
        request = null
    }

    /** [page] : ce que rend [READ], à l'instant [time]. */
    private fun decode(page: String, limit: Int, time: Long): Reply = try {
        val (age, text) = JSONArray(page).let { it.getLong(0) to it.optString(1) }
        if (text.length >= limit) throw IOException("Réponse trop longue")
        Reply(200, emptyMap(), text, time - age)
    } catch (error: JSONException) {
        throw IOException(error)
    }

    private inner class Client : WebViewClient() {
        /** Ni icône, ni script : la page de vérification d'un pare-feu s'adresse à quelqu'un, ce n'est pas à l'appli d'y répondre. */
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
            if (request.isForMainFrame) null else WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

        override fun onPageFinished(view: WebView, url: String) {
            val asked = request ?: return // elle s'est déjà terminée par une erreur
            view.evaluateJavascript(READ.replace("LIMIT", "${asked.limit}")) { page ->
                val time = SystemClock.elapsedRealtime()
                if (request === asked) finish { decode(page, asked.limit, time) }
            }
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            val reason = error.description.toString()
            val problem = when (error.errorCode) {
                ERROR_HOST_LOOKUP -> UnknownHostException(reason)
                ERROR_FAILED_SSL_HANDSHAKE -> SSLException(reason)
                else -> IOException(reason)
            }
            finish { throw problem }
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            val isDate = error.primaryError == SslError.SSL_DATE_INVALID
            val problem = SSLException(if (isDate) CertificateExpiredException() else CertificateException("$error"))
            finish { throw problem }
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
            val refusal = Reply(response.statusCode, response.responseHeaders.orEmpty(), "", SystemClock.elapsedRealtime())
            finish { refusal }
            view.loadUrl("about:blank") // la page d'erreur n'a rien à faire en mémoire, et certaines se rechargent seules
        }

        /** Android a repris la mémoire du navigateur. Sans cette méthode, il fermerait aussi l'appli. */
        @TargetApi(Build.VERSION_CODES.O)
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (view !== web) {
                view.destroy()
                return true
            }
            finish { throw IOException("Le navigateur intégré s'est arrêté, sans doute faute de mémoire") }
            discard()
            return true
        }
    }

    /** Cache le texte à mesure qu'il arrive. Le mettre en page prendrait des secondes, et personne ne le voit. */
    private class Hider : WebChromeClient() {
        override fun onProgressChanged(view: WebView, progress: Int) {
            view.evaluateJavascript("document.documentElement.style.display = 'none'", null)
        }
    }

    private companion object {
        const val TIMEOUT_S = 40L // sur un petit processeur, il lui faut déjà plusieurs secondes pour démarrer

        /** Le temps passé depuis le début de la réponse, en millisecondes, et son texte, coupé s'il est trop long. */
        const val READ = """[
  Math.round(performance.now() - performance.getEntriesByType("navigation")[0].responseStart),
  document.body.textContent.slice(0, LIMIT)
]"""
    }
}
