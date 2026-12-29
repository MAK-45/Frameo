package io.github.mak45.cadre

import android.app.Application
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import io.github.mak45.cadre.net.Browser
import io.github.mak45.cadre.net.Reply
import io.github.mak45.cadre.net.isAboutIdentity
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException
import java.security.cert.CertificateException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLProtocolException

/** Le navigateur intégré, sans rien à l'écran. Ici il n'ouvre rien : le test dit à sa place ce qu'il a trouvé. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27], application = Application::class)
class BrowserTest {
    private val main = Looper.getMainLooper()
    private val network = Executors.newSingleThreadExecutor()
    private val browser = Browser(RuntimeEnvironment.getApplication(), Handler(main)).apply { open() }

    private val web get() = shadowOf(browser.web)

    @After
    fun stop() {
        network.shutdownNow()
    }

    @Test
    fun `rien n'est cree avant la premiere demande, et tout est rendu a la fin`() {
        assertNull(browser.web)
        val reply = ask()
        val first = browser.web!!
        assertTrue(browser.isRunning)
        assertEquals("il ouvre l'adresse, avec la clé", "$URL Cle", "${web.lastLoadedUrl} ${web.lastAdditionalHttpHeaders["apikey"]}")
        read()("""{"é":"« 1 »"}""")
        assertEquals("""{"é":"« 1 »"}""", result(reply)!!.body)

        ask()
        assertSame("il ressert", first, browser.web)
        browser.close()
        assertTrue(shadowOf(first).wasDestroyCalled())
        assertNull(browser.web)
        assertFalse(browser.isRunning)
    }

    @Test
    fun `une demande abandonnee se termine tout de suite, sans rien creer`() {
        val reply = ask()
        browser.close()
        assertNull(result(reply))
        assertNull(result(ask()))
        assertNull(browser.web)
    }

    @Test
    fun `une reponse en retard n'est pas prise pour la suivante`() {
        val first = ask()
        val late = read()
        web.webViewClient.onReceivedHttpError(browser.web, page, WebResourceResponse("", "", 502, "Bad Gateway", emptyMap(), null))
        assertEquals(502, result(first)!!.status)

        val second = ask()
        late("vieux")
        read()("neuf")
        assertEquals("neuf", result(second)!!.body)
    }

    @Test
    fun `un refus arrive avec sa reference, et la page du pare-feu ne reste pas`() {
        val reply = ask()
        val refusal = WebResourceResponse("text/html", "utf-8", 403, "Forbidden", mapOf("Content-Type" to "text/html", "cf-ray" to "a7-CDG"), null)
        web.webViewClient.onReceivedHttpError(browser.web, page, refusal)
        val refused = result(reply)!!
        assertEquals(listOf("403", "text/html", "a7-CDG"), listOf("${refused.status}", refused.header("content-type"), refused.header("CF-RAY")))
        assertEquals("about:blank", web.lastLoadedUrl)
    }

    @Test
    fun `rien d'autre que l'adresse demandee n'est charge`() {
        ask()
        assertNull(web.webViewClient.shouldInterceptRequest(browser.web, page))
        assertNotNull("ni image ni script", web.webViewClient.shouldInterceptRequest(browser.web, Load(isMain = false)))
    }

    @Test
    fun `une reponse trop longue est refusee`() {
        val reply = ask()
        read()("x".repeat(LIMIT))
        val error = assertThrows(ExecutionException::class.java) { result(reply) }.cause
        assertEquals("Réponse trop longue", (error as IOException).message)
    }

    @Test
    fun `un certificat refuse n'est pas confondu avec un chiffrement trop ancien`() {
        assertTrue(SSLHandshakeException("").apply { initCause(CertificateException("Trust anchor for certification path not found")) }.isAboutIdentity)
        assertTrue(SSLPeerUnverifiedException("Hostname not verified").isAboutIdentity)
        assertFalse(SSLProtocolException("TLSV1_ALERT_PROTOCOL_VERSION").isAboutIdentity)
    }

    /** Demande depuis un autre thread, comme l'appli, et laisse le navigateur ouvrir l'adresse. */
    private fun ask(): Future<Reply?> {
        val reply = network.submit<Reply?> { browser.get(URL, mapOf("apikey" to "Cle"), LIMIT) }
        while (shadowOf(main).isIdle) Thread.sleep(1)
        shadowOf(main).idle()
        return reply
    }

    /** La page est arrivée. Rend de quoi donner son texte à l'appli, qui vient de le demander. */
    private fun read(): (String) -> Unit {
        web.webViewClient.onPageFinished(browser.web, URL)
        val callback = web.lastEvaluatedJavascriptCallback
        return { text -> callback.onReceiveValue("${JSONArray().put(40).put(text)}") }
    }

    private fun result(reply: Future<Reply?>): Reply? {
        shadowOf(main).idle()
        return reply.get(5, TimeUnit.SECONDS)
    }

    private class Load(private val isMain: Boolean) : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(URL)
        override fun isForMainFrame() = isMain
        override fun isRedirect() = false
        override fun hasGesture() = false
        override fun getMethod() = "GET"
        override fun getRequestHeaders() = emptyMap<String, String>()
    }

    private companion object {
        const val URL = "https://trains.invalid/"
        const val LIMIT = 1_000
        val page = Load(isMain = true)
    }
}
