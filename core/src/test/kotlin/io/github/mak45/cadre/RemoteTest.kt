package io.github.mak45.cadre

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import io.github.mak45.cadre.config.ConfigStore
import io.github.mak45.cadre.config.defaultConfig
import io.github.mak45.cadre.remote.HttpServer
import io.github.mak45.cadre.remote.PinGuard
import io.github.mak45.cadre.remote.QrCode
import io.github.mak45.cadre.remote.RemoteApi
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL

class RemoteTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var store: ConfigStore
    private lateinit var server: HttpServer
    private val control = FakeFrame()
    private val pin get() = store.current["remote"].text("pin")

    @Before
    fun start() {
        store = ConfigStore(File(folder.root, "reglages.json"), testSchema, defaultConfig())
        val api = RemoteApi(store, testSchema, control, { if (it == "index.html") "<h1>Cadre</h1>".toByteArray() else null })
        server = HttpServer(api::handle)
        server.start(18_080, attempts = 50)
    }

    @After
    fun stop() = server.stop()

    @Test
    fun `la page est publique mais pas les reglages`() {
        assertEquals(200 to "<h1>Cadre</h1>", call("GET", "/", code = null))
        assertEquals(404, call("GET", "/absent.js", code = null).first)
        assertEquals(404, call("GET", "/../reglages.json", code = null).first)
        assertEquals(404, call("GET", "/%2e%2e%2freglages.json", code = null).first)
        assertEquals(401, call("GET", "/api/config", code = null).first)
        assertEquals(401, call("GET", "/api/state", code = "000").first)
        assertEquals(200, call("GET", "/api/config").first)
    }

    @Test
    fun `le telephone modifie les reglages`() {
        val (status, body) = call("PATCH", "/api/config", """{"display":{"brightness":35},"pinned":"clock-1"}""")
        assertEquals(200, status)
        assertEquals(35, JSONObject(body).getJSONObject("display").getInt("brightness"))
        assertEquals("clock-1", store.current.pinned)
    }

    @Test
    fun `les actions arrivent jusqu'au cadre`() {
        assertEquals(200, call("POST", "/api/action", """{"action":"next"}""").first)
        assertEquals(listOf("next"), control.actions)
        assertEquals(400, call("POST", "/api/action", """{"action":"exploser"}""").first)
        assertEquals(400, call("POST", "/api/action", "pas du json").first)
        assertEquals(400, call("POST", "/api/action", "{}").first)
        assertEquals(404, call("GET", "/api/inconnu").first)
    }

    @Test
    fun `sans Internet la recherche de ville le dit clairement`() {
        assertEquals(1, JSONObject(call("GET", "/api/places?q=Lyon").second).getJSONArray("places").length())
        val (status, body) = call("GET", "/api/places?q=panne")
        assertEquals(503, status)
        assertTrue(body, "Internet" in body)
    }

    @Test
    fun `une requete malformee ou enorme ne fait pas tomber le serveur`() {
        assertTrue(raw("n'importe quoi\r\n\r\n").startsWith("HTTP/1.1 400"))
        assertTrue(raw("GET /${"a".repeat(20_000)} HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 431"))
        assertTrue(raw("PATCH /api/config HTTP/1.1\r\nContent-Length: 99999999\r\n\r\n").startsWith("HTTP/1.1 413"))
        assertTrue(raw("PATCH /api/config HTTP/1.1\r\nContent-Length: -5\r\n\r\n").startsWith("HTTP/1.1 413"))
        assertTrue(raw("GET /%zz HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 400"))
        assertEquals("toujours debout", 200, call("GET", "/api/state").first)
    }

    @Test
    fun `le serveur se relance et prend un autre port si le sien est occupe`() {
        val second = HttpServer { error("inutilisé") }
        second.start(server.port, attempts = 5)
        assertTrue(second.port > server.port)
        second.stop()
        assertEquals(0, second.port)
        val port = server.port
        server.stop()
        assertThrows(java.io.IOException::class.java) { Socket("127.0.0.1", port).close() }
        server.start(port)
        assertEquals(200, call("GET", "/api/state").first)
    }

    @Test
    fun `les essais de code au hasard sont bloques de plus en plus longtemps`() {
        var now = 0L
        val guard = PinGuard { now }
        repeat(5) { assertEquals(PinGuard.Verdict.REFUSED, guard.check("1234", "000$it")) }
        assertEquals("même le bon code attend", PinGuard.Verdict.BLOCKED, guard.check("1234", "1234"))
        now += 30_000
        assertEquals(PinGuard.Verdict.REFUSED, guard.check("1234", "9999"))
        now += 30_000
        assertEquals(PinGuard.Verdict.BLOCKED, guard.check("1234", "1234"))
        now += 30_000
        assertEquals(PinGuard.Verdict.ACCEPTED, guard.check("1234", "1234"))
        repeat(20) { assertEquals("ouvrir la page n'est pas un essai", PinGuard.Verdict.REFUSED, guard.check("1234", null)) }
        assertEquals(PinGuard.Verdict.ACCEPTED, guard.check("1234", "1234"))
    }

    @Test
    fun `les QR codes sont lisibles par un vrai lecteur`() {
        val texts = (1..106).map { "a".repeat(it) } + listOf(
            "http://192.168.1.23:8080/#code=482913", "http://10.0.0.7:8089/#code=1234", "Éléphant à Noël ☃",
        )
        texts.forEach { assertEquals(it, scan(QrCode.encode(it))) }
        assertThrows(IllegalArgumentException::class.java) { QrCode.encode("a".repeat(107)) }
    }

    @Test
    fun `le QR code respecte la taille de la norme`() {
        val qr = QrCode.encode("http://192.168.1.23:8080/#code=482913")
        assertEquals(29, qr.size)
        assertTrue(qr.isDark(0, 0))
        assertFalse(qr.isDark(1, 1))
    }

    private fun scan(qr: QrCode): String {
        val scale = 4
        val side = (qr.size + 8) * scale
        val pixels = IntArray(side * side) { i ->
            val x = i % side / scale - 4
            val y = i / side / scale - 4
            if (x in 0 until qr.size && y in 0 until qr.size && qr.isDark(x, y)) 0x000000 else 0xFFFFFF
        }
        val result = QRCodeReader().decode(
            BinaryBitmap(HybridBinarizer(RGBLuminanceSource(side, side, pixels))),
            mapOf(DecodeHintType.CHARACTER_SET to "UTF-8", DecodeHintType.PURE_BARCODE to true),
        )
        assertEquals(BarcodeFormat.QR_CODE, result.barcodeFormat)
        return result.text
    }

    private fun call(method: String, path: String, body: String? = null, code: String? = pin): Pair<Int, String> {
        val connection = URL("http://127.0.0.1:${server.port}$path").openConnection() as HttpURLConnection
        // HttpURLConnection (JDK) ne connaît pas PATCH : on passe par une socket pour cette méthode.
        if (method == "PATCH") {
            val content = body.orEmpty().toByteArray()
            val answer = raw("PATCH $path HTTP/1.1\r\nX-Pin: $code\r\nContent-Length: ${content.size}\r\n\r\n$body")
            return answer.split(' ')[1].toInt() to answer.substringAfter("\r\n\r\n")
        }
        connection.requestMethod = method
        code?.let { connection.setRequestProperty("X-Pin", it) }
        if (body != null) {
            connection.doOutput = true
            connection.outputStream.use { it.write(body.toByteArray()) }
        }
        val status = connection.responseCode
        val stream = if (status < 400) connection.inputStream else connection.errorStream
        return status to stream.use { it.readBytes().decodeToString() }
    }

    private fun raw(request: String): String = Socket("127.0.0.1", server.port).use {
        it.soTimeout = 5000
        it.getOutputStream().write(request.toByteArray())
        val answer = StringBuilder()
        try {
            val input = it.getInputStream()
            while (true) answer.append(input.read().takeIf { c -> c >= 0 }?.toChar() ?: break)
        } catch (_: java.net.SocketException) {
            // Le serveur ferme sans lire la fin d'une requête refusée.
        }
        answer.toString()
    }
}
