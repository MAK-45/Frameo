package io.github.mak45.cadre

import android.os.Looper
import android.os.SystemClock
import android.widget.TextView
import io.github.mak45.cadre.engine.ScreenMode
import io.github.mak45.cadre.net.Browser
import io.github.mak45.cadre.net.Reply
import io.github.mak45.cadre.net.httpGet
import io.github.mak45.cadre.remote.HttpServer
import io.github.mak45.cadre.remote.Response
import io.github.mak45.cadre.trains.Trouble
import io.github.mak45.cadre.trains.parisTime
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ssl.SSLException

/** L'écran Trains dans l'appli entière, face à un faux Île-de-France Mobilités. Rien ne va sur Internet. */
class TrainsScreenTest : FrameTest() {
    /** Clés reçues par le faux serveur, une par demande. */
    private val keys = CopyOnWriteArrayList<String?>()
    private val agents = CopyOnWriteArrayList<String?>()
    private var answer: () -> Response = ::timetable

    /** Retard de l'horloge du cadre sur celle des gares. */
    private var frameLateBy = 0L
    private val server = HttpServer { request ->
        keys += request.header("apikey")
        agents += request.header("user-agent")
        answer()
    }

    @Before
    fun prepare() {
        SystemClock.setCurrentTimeMillis(Instant.parse("${DAY}T13:44:00Z").toEpochMilli())
        server.start(18_300)
        app.trains.url = "http://127.0.0.1:${server.port}/"
    }

    @After
    fun stopServer() = server.stop()

    @Test
    fun `depuis le menu, il ne manque que la cle, et les trains arrivent des qu'elle est collee`() {
        open()
        stage.panels.openMenu()
        press("Trains, Ajouter")
        assertEquals("trains-1", app.store.current.pinned)
        assertNotNull("on arrive droit sur ses réglages", find(stage.panels) { it is TextView && it.text == "Clé Île-de-France Mobilités" })
        assertEquals("rien à demander sans clé", 0, keys.size)

        app.store.update { it.change("trains-1", "key", KEY) }
        stage.panels.close()
        settle(2_000)
        assertEquals("trains-1", stage.shownScreen)
        assertEquals(listOf(KEY), keys)
        assertTrue("le cadre dit son nom, pas celui d'Android : $agents", agents.single()!!.startsWith("CadrePhoto/"))
        val now = app.trains.now
        assertEquals(listOf("PAPE", "PUCA"), app.trains.timetable!!.upcoming(now).map { it.mission })
        Captures.save("trains-appli") { stage.draw(it) }

        stage.panels.openMenu()
        settle(500)
        Captures.save("trains-menu") { stage.draw(it) }
        press("Horloge")
        assertEquals("clock-1", stage.shownScreen)
        press("Trains")
        assertEquals("un seul appui pour revenir", "trains-1", stage.shownScreen)
    }

    @Test
    fun `les trains restent vingt minutes, puis l'ecran devient noir et un doigt ramene l'affichage habituel`() {
        show("""},{"id":"clock-2","type":"clock"}]}""", pinned = "")
        settle(2 * 60_000)
        assertEquals("ils ne défilent pas d'eux-mêmes", "clock-2", stage.shownScreen)
        tap()
        press("Trains")
        assertFalse("le menu s'efface : on veut lire les horaires", stage.panels.isOpen)
        assertEquals("trains-1", stage.shownScreen)
        settle(19 * 60_000)
        assertEquals("trains-1", stage.shownScreen)
        assertTrue("une demande par minute : ${keys.size}", keys.size in 19..21)

        settle(60_000)
        assertEquals(ScreenMode.BLACK, stage.shownMode)
        assertTrue("éteint par Android, il ne réagirait peut-être plus au doigt", keepsScreenOn())
        assertEquals(0f, window.attributes.screenBrightness, 0f)
        Captures.save("trains-puis-noir") { stage.draw(it) }
        val asked = keys.size
        val wakeUp = shadowOf(Looper.getMainLooper()).nextScheduledTaskTime.toMillis() - SystemClock.uptimeMillis()
        assertTrue("rien à faire avant longtemps : $wakeUp ms", wakeUp <= 0 || wakeUp > 3_600_000)
        settle(10 * 3_600_000)
        assertEquals("noir jusqu'au retour", ScreenMode.BLACK, stage.shownMode)
        assertEquals("et plus rien n'est demandé", asked, keys.size)

        tap()
        tap()
        settle(1_500)
        assertEquals(ScreenMode.DAY, stage.shownMode)
        assertEquals("clock-1", stage.shownScreen)
        assertEquals("le défilement reprend", "", app.store.current.pinned)
        assertFalse("le doigt qui rallume n'ouvre pas le menu, même s'il insiste", stage.panels.isOpen)
        tap()
        assertTrue("le suivant, oui", stage.panels.isOpen)
    }

    @Test
    fun `toucher l'ecran prolonge les trains, et les choisir au telephone rallume l'ecran noir`() {
        show()
        settle(15 * 60_000)
        tap()
        settle(15 * 60_000)
        assertEquals("quelqu'un les regarde encore", "trains-1", stage.shownScreen)
        settle(6 * 60_000)
        assertEquals(ScreenMode.BLACK, stage.shownMode)

        pin("trains-1")
        assertEquals(ScreenMode.DAY, stage.shownMode)
        settle(21 * 60_000)
        assertEquals("puis de nouveau le noir", ScreenMode.BLACK, stage.shownMode)
    }

    @Test
    fun `sans limite, les trains restent a l'ecran`() {
        show(""","stay":"0"}]}""")
        settle(5 * 3_600_000)
        assertEquals("trains-1", stage.shownScreen)
        assertTrue("la clé doit durer toute la journée", keys.size <= 5 * 60 + 5)
    }

    @Test
    fun `les horaires ne sont demandes que lorsqu'on les regarde`() {
        show()
        assertEquals(1, keys.size)
        settle(2 * 60_000 + 30_000)
        assertEquals("une fois par minute", 3, keys.size)

        pin("clock-1")
        settle(30 * 60_000)
        assertEquals("plus rien quand l'horloge les remplace", 3, keys.size)

        pin("trains-1")
        assertEquals("ils sont redemandés au retour", 4, keys.size)
        pin("clock-1")
        pin("trains-1")
        assertEquals("mais pas deux fois de suite", 4, keys.size)
        assertNotNull(app.trains.timetable)
    }

    @Test
    fun `l'aller et le retour se partagent la cle et les demandes`() {
        show(""","from":"58566","to":"47875"},{"id":"trains-2","type":"trains"}]}""")
        fun missions() = app.trains.timetable!!.upcoming(app.trains.now).map { it.mission }
        assertEquals("de Paris vers Argenteuil", listOf("EAPE"), missions())
        pin("trains-2")
        assertEquals(listOf("PAPE", "PUCA"), missions())
        assertEquals("un trajet jamais vu est demandé tout de suite", 2, keys.size)
        for (i in 1..5) {
            settle(30_000)
            pin("trains-1")
            assertEquals(listOf("EAPE"), missions())
            settle(30_000)
            pin("trains-2")
        }
        assertTrue("${keys.size} demandes en cinq minutes", keys.size <= 7)
        assertEquals("la clé du premier sert au second", setOf(KEY), keys.toSet())
    }

    @Test
    fun `un refus est explique, et une nouvelle cle est essayee tout de suite`() {
        answer = { Response(401, "application/json", """{"message":"Unauthorized"}""".toByteArray()) }
        show()
        assertEquals(Trouble.KEY to "Erreur 401", app.trains.trouble to app.trains.detail)
        settle(5 * 60_000)
        assertEquals("insister ne sert à rien", 1, keys.size)
        Captures.save("trains-cle-refusee") { stage.draw(it) }
        pin("clock-1")
        pin("trains-1")
        assertEquals("revenir non plus", 1, keys.size)

        answer = ::timetable
        app.store.update { it.change("trains-1", "key", "Nouvelle123") }
        settle(1_000)
        assertEquals(listOf(KEY, "Nouvelle123"), keys)
        assertNull(app.trains.trouble)
        assertNotNull(app.trains.timetable)
    }

    @Test
    fun `une panne garde les derniers horaires et se termine toute seule`() {
        show()
        val before = app.trains.timetable
        answer = { Response(502, "text/html", "<html>".toByteArray()) }
        settle(4 * 60_000)
        assertEquals(Trouble.SERVICE to "Erreur 502", app.trains.trouble to app.trains.detail)
        assertEquals("ils restent à l'écran", before, app.trains.timetable)
        val failures = keys.size
        pin("clock-1")
        pin("trains-1")
        assertEquals("revenir réessaie tout de suite", failures + 1, keys.size)
        answer = { Response(200, "application/json", "pas du JSON".toByteArray()) }
        settle(5 * 60_000)
        assertEquals(Trouble.SERVICE, app.trains.trouble)
        answer = ::timetable
        settle(5 * 60_000)
        assertNull(app.trains.trouble)
    }

    @Test
    fun `un refus passager du pare-feu ne se voit pas a l'ecran`() {
        show()
        val before = app.trains.timetable
        answer = { Response(403, "text/html", "<html>".toByteArray(), mapOf("CF-RAY" to "a7-CDG")) }
        settle(61_000)
        assertEquals(Trouble.ROBOT to "Erreur 403, référence a7-CDG", app.trains.trouble to app.trains.detail)
        assertEquals("les derniers horaires restent", before, app.trains.timetable)
        answer = ::timetable
        settle(15_000)
        assertNull("redemandés tout de suite, ils reviennent", app.trains.trouble)
    }

    @Test
    fun `si Android est trop vieux pour le site, le navigateur integre prend le relais tant que l'ecran est la`() {
        val browser = replaceBrowser { httpGet("http://127.0.0.1:${server.port}/", it, 1_000_000) }
        show()
        assertNull(app.trains.trouble)
        assertEquals(listOf("PAPE", "PUCA"), app.trains.timetable!!.upcoming(app.trains.now).map { it.mission })
        settle(2 * 60_000 + 30_000)
        assertEquals("une fois par minute", listOf(KEY, KEY, KEY), keys)
        assertTrue("il ressert d'une minute à l'autre", browser.isRunning)

        pin("clock-1")
        assertFalse("sa mémoire est rendue", browser.isRunning)
        settle(5 * 60_000)
        assertEquals("et plus rien n'est demandé", 3, keys.size)
        pin("trains-1")
        assertEquals(4, keys.size)
    }

    @Test
    fun `une demande abandonnee par le navigateur integre n'est pas une panne`() {
        val replies = mutableListOf<() -> Reply?>({ null }, { httpGet("http://127.0.0.1:${server.port}/", emptyMap(), 1_000_000) })
        replaceBrowser { replies.removeAt(0)() }
        show()
        assertNull(app.trains.trouble)
        assertNotNull(app.trains.timetable)
    }

    @Test
    fun `une liaison qui n'est pas sure est refusee, et l'ecran dit pourquoi`() {
        val browser = replaceBrowser { throw SSLException("net::ERR_SSL_VERSION_OR_CIPHER_MISMATCH") }
        show()
        assertEquals(Trouble.SECURITY to "SSLException : net::ERR_SSL_VERSION_OR_CIPHER_MISMATCH", app.trains.trouble to app.trains.detail)
        assertEquals("la clé n'est pas partie", 0, keys.size)
        Captures.save("trains-liaison-refusee") { stage.draw(it) }
        app.trains.url = "http://127.0.0.1:${server.port}/"
        browser.close()
        settle(20_000)
        assertNull("il réessaie de lui-même", app.trains.trouble)
    }

    @Test
    fun `le compte a rebours suit l'heure des gares, meme si celle du cadre est fausse`() {
        frameLateBy = 3 * 60_000
        show()
        fun left() = app.trains.timetable!!.next(app.trains.now)!!.minutesLeft(app.trains.now)
        assertEquals("il est 14:44 pour le cadre", "14:47", parisTime(app.trains.now))
        assertEquals("un train à 14:51:30", 4, left())
        settle(2 * 60_000)
        assertEquals("14:49", parisTime(app.trains.now))
        assertEquals(2, left())
    }

    /** Un site avec lequel Android n'arrive pas à s'entendre, et un navigateur intégré qui répond [answer] aux en-têtes reçus. */
    private fun replaceBrowser(answer: (Map<String, String>) -> Reply?): Browser {
        app.trains.url = "https://127.0.0.1:${server.port}/" // ce serveur ne sait pas chiffrer
        app.trains.browser = object : Browser(app, app.main) {
            override fun get(url: String, headers: Map<String, String>, limit: Int): Reply? {
                isRunning = true
                return answer(headers)
            }
        }
        return app.trains.browser
    }

    /** Ouvre l'appli avec une horloge et un écran Trains. [end] complète ses réglages, et la liste des écrans. */
    private fun show(end: String = "}]}", pinned: String = "trains-1") {
        val screens = """[{"id":"clock-1","type":"clock"},{"id":"trains-1","type":"trains","key":"$KEY"$end"""
        app.store.update(JSONObject("""{"pinned":"$pinned","screens":$screens"""))
        open()
        assertEquals(pinned.ifEmpty { "clock-1" }, stage.shownScreen)
    }

    private fun pin(id: String) {
        app.store.update(JSONObject().put("pinned", id))
        settle(1_000)
        assertEquals(id, stage.shownScreen)
    }

    /** Un omnibus à 14:51, un direct à 14:53 et un train dans l'autre sens : une heure de moins en temps universel. */
    private fun timetable(): Response {
        val now = Instant.ofEpochMilli(SystemClock.elapsedRealtime() + frameLateBy)
        fun call(station: String, name: String, time: String) =
            """{"StopPointRef":{"value":"STIF:StopArea:SP:$station:"},"StopPointName":[{"value":"$name"}],
            |"DeparturePlatformName":{"value":"22"},"DepartureStatus":"ON_TIME","ArrivalStatus":"ON_TIME",
            |"ExpectedArrivalTime":"${DAY}T$time.000Z","AimedDepartureTime":"${DAY}T$time.000Z","ExpectedDepartureTime":"${DAY}T$time.000Z"}""".trimMargin()
        fun journey(mission: String, vararg calls: String) =
            """{"JourneyNote":[{"value":"$mission"}],"EstimatedCalls":{"EstimatedCall":[${calls.joinToString()}]}}"""
        val journeys = listOf(
            journey("PUCA", call("47875", "Argenteuil", "13:53:20"), call("58566", "Paris Saint-Lazare", "14:03:00")),
            journey("PAPE", call("47875", "Argenteuil", "13:51:30"), call("43113", "Colombes", "13:56:00"), call("58566", "Paris Saint-Lazare", "14:08:00")),
            journey("EAPE", call("58566", "Paris Saint-Lazare", "13:52:00"), call("47875", "Argenteuil", "14:09:00")),
        )
        val body = """{"Siri":{"ServiceDelivery":{"ResponseTimestamp":"$now","EstimatedTimetableDelivery":[{"Status":"true",
            |"EstimatedJourneyVersionFrame":[{"EstimatedVehicleJourney":[${journeys.joinToString()}]}]}]}}}""".trimMargin()
        return Response(200, "application/json", body.toByteArray(), mapOf("Ratelimit-Remaining" to "900", "Ratelimit-Reset" to "36000"))
    }

    private companion object {
        const val DAY = "2026-12-26"
        const val KEY = "CleDeTest123"
    }
}
