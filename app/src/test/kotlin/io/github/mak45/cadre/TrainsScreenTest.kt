package io.github.mak45.cadre

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
import android.widget.TextView
import io.github.mak45.cadre.engine.ScreenMode
import io.github.mak45.cadre.engine.Stage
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
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/** L'écran Trains dans l'appli entière, face à un faux Île-de-France Mobilités. Rien ne va sur Internet. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [27], qualifiers = "w1280dp-h800dp-land-mdpi", instrumentedPackages = ["io.github.mak45.cadre"])
class TrainsScreenTest {
    private val app get() = RuntimeEnvironment.getApplication() as CadreApp
    private val stage: Stage get() = app.remote.display!!
    private var controller: ActivityController<MainActivity>? = null

    /** Clés reçues par le faux serveur, une par demande. */
    private val keys = CopyOnWriteArrayList<String?>()
    private var answer: () -> Response = ::timetable

    /** Retard de l'horloge du cadre sur celle des gares. */
    private var frameLateBy = 0L
    private val server = HttpServer { request ->
        keys += request.header("apikey")
        answer()
    }

    @Before
    fun prepare() {
        SystemClock.setCurrentTimeMillis(Instant.parse("${DAY}T13:44:00Z").toEpochMilli())
        server.start(18_300)
        app.trains.url = "http://127.0.0.1:${server.port}/"
    }

    @After
    fun close() {
        controller?.pause()?.stop()?.destroy()
        app.store.update(JSONObject("""{"remote":{"enabled":false}}"""))
        app.network.submit {}.get()
        server.stop()
    }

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
        assertEquals(Trouble.KEY, app.trains.trouble)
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
        assertEquals(Trouble.SERVICE, app.trains.trouble)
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

    private val window get() = controller!!.get().window
    private fun keepsScreenOn() = window.attributes.flags and FLAG_KEEP_SCREEN_ON != 0

    /** Un doigt au milieu de l'écran. */
    private fun tap() {
        val time = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            stage.dispatchTouchEvent(MotionEvent.obtain(time, time + 40, action, stage.width / 2f, stage.height / 2f, 0))
        }
        settle(400)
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

    private fun open() {
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        settle(1_000)
    }

    /** Laisse passer [ms] sur le thread principal, en attendant les réponses du faux serveur. */
    private fun settle(ms: Long) {
        val steps = maxOf(4, ms / 5_000)
        for (i in 1..steps) {
            app.network.submit {}.get()
            app.disk.submit {}.get()
            shadowOf(Looper.getMainLooper()).idleFor(ms / steps, TimeUnit.MILLISECONDS)
        }
        app.network.submit {}.get() // une demande vient peut-être de partir
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun press(label: String) {
        find(stage.panels) { it.isClickable && it.contentDescription == label }!!.performClick()
        settle(1_000)
    }

    private fun find(view: View, matches: (View) -> Boolean): View? = when {
        matches(view) -> view
        view is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it), matches) }
        else -> null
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
