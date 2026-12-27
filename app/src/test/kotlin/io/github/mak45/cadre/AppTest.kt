package io.github.mak45.cadre

import android.Manifest
import android.app.Activity
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Environment
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
import android.widget.TextView
import io.github.mak45.cadre.clock.CLOCK_FACES
import io.github.mak45.cadre.clock.ClockView
import io.github.mak45.cadre.clock.SolidView
import io.github.mak45.cadre.engine.SCREEN_TYPES
import io.github.mak45.cadre.engine.ScreenMode
import io.github.mak45.cadre.engine.Stage
import io.github.mak45.cadre.engine.type
import io.github.mak45.cadre.scenes.ClockScene
import io.github.mak45.cadre.scenes.StreamScene
import io.github.mak45.cadre.system.DeviceInfo
import io.github.mak45.cadre.system.StartGuard
import io.github.mak45.cadre.ui.MenuMemory
import io.github.mak45.cadre.ui.OverlayView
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
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowProcess
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowWindowManagerImpl
import java.io.File
import java.net.Socket
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * L'appli entière, sur les versions d'Android rencontrées sur ces cadres. Aucun de ces tests n'utilise Internet.
 *
 * `instrumentedPackages` : sans lui, `System.currentTimeMillis()` donnerait l'heure réelle et non l'heure simulée.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [27, 30], qualifiers = "w1280dp-h800dp-land-mdpi", instrumentedPackages = ["io.github.mak45.cadre"])
class AppTest {
    private val app get() = RuntimeEnvironment.getApplication() as CadreApp
    private val stage: Stage get() = app.remote.display!!
    private var controller: ActivityController<MainActivity>? = null

    @Before
    fun prepare() {
        clockAt(18, 7)
        shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        app.photos.rescan()
    }

    @After
    fun close() {
        controller?.pause()?.stop()?.destroy()
        app.store.update(JSONObject("""{"remote":{"enabled":false}}"""))
        app.network.submit {}.get()
        assertEquals("aucune erreur, même sur un thread secondaire", "", crashReport())
    }

    @Test
    fun `au premier demarrage, sans photo ni ville, l'horloge s'affiche`() {
        open()
        assertEquals("clock-1", stage.shownScreen)
        assertEquals(ScreenMode.DAY, stage.shownMode)
        assertTrue("l'écran reste allumé", keepsScreenOn())
        Captures.save("appli-premier-demarrage") { stage.draw(it) }
    }

    @Test
    fun `les photos du dossier defilent, puis cedent la place si elles disparaissent`() {
        val folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        listOf("a" to Color.RED, "b" to Color.GREEN, "c" to Color.BLUE).forEach { (name, color) -> photo(File(folder, "$name.jpg"), color) }
        configure("""{"overlay":{"clock":false,"weather":false},"screens":[
            {"id":"p","type":"photos","interval":"10","shuffle":false},{"id":"h","type":"clock"}]}""")
        app.photos.rescan()
        open()
        assertEquals("p", stage.shownScreen)
        assertColor("première photo", Color.RED)
        settle(12_000)
        assertColor("dix secondes plus tard", Color.GREEN)
        stage.next(-1)
        settle(3_000)
        assertColor("retour en arrière", Color.RED)
        stage.next(-1)
        settle(3_000)
        assertColor("la dernière, en revenant avant la première", Color.BLUE)

        folder.listFiles()!!.forEach { it.delete() }
        app.photos.rescan()
        settle(3_000)
        assertEquals("plus de photo : l'horloge prend le relais", "h", stage.shownScreen)
    }

    @Test
    fun `l'acces aux photos refuse est explique`() {
        shadowOf(app).denyPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        val photos = app.store.current.screens.first { it.kind.id == "photos" }
        assertTrue(photos.type.missing(app, photos)!!.startsWith("L'accès aux photos est refusé"))
    }

    @Test
    fun `chaque type d'ecran s'ouvre et se ferme`() {
        app.weather.latest = sampleWeather()
        open()
        val urls = mapOf("web" to "http://127.0.0.1:9/", "stream" to "http://127.0.0.1:9/")
        for (type in SCREEN_TYPES) {
            val screen = JSONObject().put("id", "x-${type.id}").put("type", type.id).put("url", urls[type.id].orEmpty())
            app.store.update(JSONObject().put("screens", org.json.JSONArray().put(screen)))
            settle(1_500)
            assertEquals("x-${type.id}", stage.shownScreen)
            Captures.save("appli-ecran-${type.id}") { stage.draw(it) }
        }
    }

    @Test
    fun `tous les menus s'affichent`() = showMenus("paysage", 1280, 800)

    @Test
    @Config(sdk = [27], qualifiers = "w800dp-h1280dp-port-mdpi")
    fun `tous les menus s'affichent en portrait`() = showMenus("portrait", 800, 1280)

    private fun showMenus(name: String, width: Int, height: Int) {
        app.weather.latest = sampleWeather()
        installFrameo()
        open()
        stage.panels.openMenu()
        settle(500)
        val overlay = (0 until stage.childCount).map(stage::getChildAt).single { it is OverlayView }
        assertEquals("l'heure des photos ne transparaît pas sous le menu", 0f, overlay.alpha)
        Captures.save("menu-$name", width, height) { stage.draw(it) }
        app.store.update { it.change("clock-1", "face", "analog") }
        app.store.update(JSONObject("""{"pinned":"clock-1"}"""))
        settle(1_500)
        assertTrue("choisir un mode laisse le menu ouvert, pour voir le résultat derrière", stage.panels.isOpen)
        Captures.save("menu-horloge-$name", width, height) { stage.draw(it) }
        for (section in listOf("screens") + app.schema.groups.map { it.id } + listOf("tablet", "info")) {
            stage.panels.openSettings(section)
            settle(500)
            Captures.save("reglages-$section-$name", width, height) { stage.draw(it) }
        }
        assertNotNull("Frameo reste accessible tant qu'elle n'est pas désactivée", run { stage.panels.openSettings("tablet"); labelled("Frameo") })
        configure("""{"night":{"enabled":true,"weekend":"other"}}""")
        stage.panels.openSettings("night")
        settle(500)
        Captures.save("reglages-night-complet-$name", width, height) { stage.draw(it) }
        app.store.update { it.add("trains") }
        stage.panels.openSettings("screens", "trains-1")
        settle(500)
        Captures.save("reglages-trains-$name", width, height) { stage.draw(it) }
        configure("""{"night":{"enabled":false},"pinned":"clock-1"}""")
        for (face in listOf("analog", "flaps")) {
            app.store.update { it.change("clock-1", "face", face) }
            stage.panels.openSettings("screens", "clock-1")
            settle(500)
            Captures.save("reglages-horloge-$face-$name", width, height) { stage.draw(it) }
        }
        stage.panels.back()
        assertTrue("d'un écran, Retour revient à la liste", stage.panels.isOpen)
        stage.panels.back()
        assertFalse("puis ferme les réglages", stage.panels.isOpen)
        assertEquals(1f, overlay.alpha)
    }

    @Test
    fun `le menu change de mode, de cadran, et ajoute un type d'ecran encore jamais utilise`() {
        open()
        stage.panels.openMenu()
        press("Horloge")
        assertEquals("clock-1", app.store.current.pinned)
        press("Épurée")
        assertEquals("minimal", app.store.current.screen("clock-1")!!.values.text("face"))
        assertTrue(stage.panels.isOpen)

        press("Page web, Ajouter")
        assertEquals("web-1", app.store.current.pinned)
        assertNotNull("il manque l'adresse : on arrive droit sur ses réglages", find(stage.panels) { it is TextView && it.text == "Adresse" })
        stage.panels.openMenu()
        assertNull("il n'est plus à ajouter", labelled("Page web, Ajouter"))

        press("Défilement, À tour de rôle")
        assertEquals("", app.store.current.pinned)
        press("Défilement, Régler")
        assertNotNull("un second appui ouvre les réglages", find(stage.panels) { it is TextView && it.text == "Ajouter un écran" })
    }

    @Test
    fun `glisser sur une horloge choisie dans le menu change de cadran`() {
        configure("""{"pinned":"clock-1","screens":[{"id":"clock-1","type":"clock","face":"minimal"}]}""")
        open()
        fun face() = app.store.current.screen("clock-1")!!.values.text("face")
        stage.next(1)
        assertEquals("analog", face())
        stage.next(-1)
        stage.next(-1)
        assertEquals("en boucle", CLOCK_FACES.last().id, face())
    }

    @Test
    fun `chaque cadran a sa vignette`() {
        val memory = MenuMemory(app)
        for (face in CLOCK_FACES) assertNotNull("il manque app/src/main/assets/remote/${face.image}", memory.image(face.image))
    }

    @Test
    fun `une horloge en relief impossible a dessiner est remplacee par une horloge plate`() {
        val screen = configure("""{"screens":[{"id":"h","type":"clock","face":"flaps"}]}""").screens.single()
        val scene = ClockScene(app, app, screen)
        scene.start()
        assertNotNull("l'aperçu du téléphone doit savoir où regarder", scene.surface)
        assertNotNull(find(scene.view) { it is SolidView })
        scene.onFailure(IllegalStateException("puce graphique capricieuse"))
        assertNull(find(scene.view) { it is SolidView })
        assertNotNull(find(scene.view) { it is ClockView })
        assertNull("l'aperçu revient à la fenêtre", scene.surface)
        scene.stop()
        assertEquals("rien ne reste", 0, scene.view.childCount)
    }

    @Test
    fun `le menu se referme tout seul et un cadre laisse au repos redevient un cadre`() {
        open()
        stage.panels.openMenu()
        settle(15_000)
        assertTrue(stage.panels.isOpen)
        settle(10_000)
        assertFalse(stage.panels.isOpen)
    }

    @Test
    fun `une modification du telephone s'applique tout de suite et referme le QR code`() {
        open()
        stage.panels.openSettings("remote")
        assertTrue("200" in phone("GET", "/api/state"))
        settle(500)
        assertTrue("consulter ne ferme rien : un autre téléphone peut vouloir scanner", stage.panels.isOpen)
        assertTrue("400" in phone("POST", "/api/action", """{"action":"inconnue"}"""))
        settle(500)
        assertTrue(stage.panels.isOpen)
        assertTrue("200" in phone("PATCH", "/api/config", """{"pinned":"clock-1","display":{"brightness":40}}"""))
        settle(1_500)
        assertFalse(stage.panels.isOpen)
        assertEquals("clock-1", stage.shownScreen)
        assertEquals(0.4f, activity().window.attributes.screenBrightness, 0.001f)
    }

    @Test
    fun `la nuit l'ecran devient noir, un contact le rallume, le matin il revient`() = spendNight("off", ScreenMode.BLACK, on = true)

    @Test
    fun `la nuit l'ecran peut aussi etre coupe pour de bon`() = spendNight("deep", ScreenMode.NIGHT_OFF, on = false)

    /** [on] : l'écran reste alimenté, donc sensible au doigt. Sinon, Android a le droit de l'éteindre. */
    private fun spendNight(setting: String, night: ScreenMode, on: Boolean) {
        clockAt(22, 58)
        configure("""{"display":{"timezone":"Europe/Paris"},"night":{"enabled":true,"from":"23:00","to":"07:00","mode":"$setting"}}""")
        open()
        assertEquals(ScreenMode.DAY, stage.shownMode)
        settle(3 * 60_000)
        assertEquals(night, stage.shownMode)
        assertEquals(on, keepsScreenOn())
        assertEquals("la lumière au plus bas", 0f, activity().window.attributes.screenBrightness, 0f)
        assertEquals("plus aucune scène en mémoire", "", stage.shownScreen)
        stage.stayAwake()
        settle(1_500)
        assertEquals(ScreenMode.DAY, stage.shownMode)
        settle(3 * 60_000)
        assertEquals("deux minutes sans contact : la nuit reprend", night, stage.shownMode)
        val alarm = shadowOf(app.getSystemService(android.app.AlarmManager::class.java)).scheduledAlarms.single()
        assertEquals("réveil programmé à 7 h", 7, Calendar.getInstance(app.zone).apply { timeInMillis = alarm.triggerAtMs }.get(Calendar.HOUR_OF_DAY))
        settle(8 * 3_600_000)
        assertEquals(ScreenMode.DAY, stage.shownMode)
        assertTrue(keepsScreenOn())
    }

    @Test
    fun `dans les reglages d'Android, l'ecran reste allume et le cadre revient tout seul`() {
        ShadowSettings.setCanDrawOverlays(true)
        open()
        stage.panels.openSettings("tablet")
        press("Réglages d'Android")
        assertFalse(stage.panels.isOpen)
        assertEquals(Settings.ACTION_SETTINGS, shadowOf(app).nextStartedActivity.action)
        controller!!.pause().stop() // Android passe devant
        val windows = Shadow.extract<ShadowWindowManagerImpl>(app.getSystemService(WindowManager::class.java)).views
        val button = windows.single { (it as? TextView)?.text == "← Retour au cadre" }
        assertTrue((button.layoutParams as WindowManager.LayoutParams).flags and FLAG_KEEP_SCREEN_ON != 0)

        settle(9 * 60_000)
        button.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_OUTSIDE, 0f, 0f, 0))
        settle(9 * 60_000)
        assertNull("quelqu'un s'en sert encore", shadowOf(app).nextStartedActivity)
        settle(60_000)
        assertEquals("dix minutes sans contact", MainActivity::class.java.name, shadowOf(app).nextStartedActivity.component!!.className)
        controller!!.restart().start().resume()
        settle(1_500)
        assertFalse("le bouton s'en va", button.isAttachedToWindow)
        settle(20 * 60_000)
        assertNull("et ne rappelle plus personne", shadowOf(app).nextStartedActivity)
    }

    @Test
    fun `l'ecran eteint libere tout, et le rallumer retrouve l'affichage`() {
        open()
        controller!!.pause().stop()
        settle(1_000)
        assertNull("plus aucune scène", stage.surface)
        assertEquals("", stage.shownScreen)
        controller!!.restart().start().resume()
        settle(1_500)
        assertEquals("clock-1", stage.shownScreen)
        assertNotNull(app.remote.state())
    }

    @Test
    fun `un flux garde ses proportions quand la zone visible change`() {
        val screen = app.store.update(
            JSONObject("""{"screens":[{"id":"flux","type":"stream","url":"http://127.0.0.1:1/"}]}"""),
        ).screens.single()
        val scene = StreamScene(app, app, screen)
        scene.start()
        scene.onSize(1280, 800)
        shadowOf(Looper.getMainLooper()).idle()
        fun placeIn(width: Int, height: Int): Rect {
            scene.view.measure(exactly(width), exactly(height))
            scene.view.layout(0, 0, width, height)
            return Rect(scene.surface.left, scene.surface.top, scene.surface.right, scene.surface.bottom)
        }
        assertEquals("barre d'Android visible", Rect(38, 0, 1241, 752), placeIn(1280, 752))
        assertEquals("puis masquée", Rect(0, 0, 1280, 800), placeIn(1280, 800))
        assertEquals("cadre debout", Rect(0, 390, 800, 890), placeIn(800, 1280))
        scene.stop()
    }

    @Test
    fun `apres un plantage l'appli note l'erreur et se relance sans deranger Android`() {
        val handler = Thread.getDefaultUncaughtExceptionHandler()!!
        handler.uncaughtException(Thread.currentThread(), IllegalStateException("essai"))
        assertTrue(ShadowProcess.wasKilled(Process.myPid()))
        assertTrue("essai" in crashReport())
        crashFile().delete()
    }

    @Test
    fun `si meme le mode sans echec plante, Android reprend la main`() {
        configure("""{"remote":{"enabled":false}}""") // un seul serveur à la fois
        val now = clockAt(18, 7)
        File(app.filesDir, "demarrages").writeText(List(StartGuard.LIMIT) { now }.joinToString("\n"))
        var told: Throwable? = null
        val original = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, error -> told = error }
        app.onCreate()
        assertTrue(app.safeMode)
        open()
        assertEquals("sans-echec", stage.shownScreen)
        stage.panels.openMenu()
        settle(500)
        Captures.save("menu-sans-echec") { stage.draw(it) }
        Thread.getDefaultUncaughtExceptionHandler()!!.uncaughtException(Thread.currentThread(), IllegalStateException("essai"))
        assertEquals("essai", told?.message)
        assertFalse(ShadowProcess.wasKilled(Process.myPid()))
        Thread.setDefaultUncaughtExceptionHandler(original)
        crashFile().delete()
    }

    private fun installFrameo() {
        val frameo = PackageInfo().apply {
            packageName = DeviceInfo.FRAMEO_PACKAGE
            applicationInfo = ApplicationInfo().also { it.packageName = packageName }
        }
        shadowOf(app.packageManager).installPackage(frameo)
    }

    private fun crashFile() = File(app.filesDir, "derniere-erreur.txt")
    private fun crashReport() = crashFile().let { if (it.exists()) it.readText() else "" }

    private fun open() {
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        settle(2_000)
    }

    private fun configure(json: String) = app.store.update(JSONObject(json))

    /** Envoie une requête comme le ferait la page du téléphone. Renvoie la première ligne de la réponse. */
    private fun phone(method: String, path: String, body: String = ""): String {
        val pin = app.store.current["remote"].text("pin")
        return Socket("127.0.0.1", app.remote.port).use { socket ->
            socket.soTimeout = 5_000
            socket.getOutputStream().write(
                "$method $path HTTP/1.1\r\nHost: cadre\r\nX-Pin: $pin\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray(),
            )
            socket.getInputStream().bufferedReader().readLine()
        }
    }

    /** Attend les travaux de fond, puis laisse passer [ms] sur le thread principal. */
    private fun settle(ms: Long) {
        repeat(4) {
            app.disk.submit {}.get()
            shadowOf(Looper.getMainLooper()).idleFor(ms / 4, TimeUnit.MILLISECONDS)
        }
    }

    /** Règle l'heure simulée, et la renvoie : dans ce fichier, `System.currentTimeMillis()` donne l'heure réelle. */
    private fun clockAt(hour: Int, minute: Int): Long {
        val paris = java.util.TimeZone.getTimeZone("Europe/Paris")
        val time = Calendar.getInstance(paris).apply { set(2026, Calendar.DECEMBER, 25, hour, minute, 0) }.timeInMillis
        SystemClock.setCurrentTimeMillis(time)
        return time
    }

    private fun find(view: View, matches: (View) -> Boolean): View? = when {
        matches(view) -> view
        view is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it), matches) }
        else -> null
    }

    /** Ce qu'on toucherait pour [label] : le bouton lui-même, ou la ligne qui porte ce texte. */
    private fun labelled(label: String) =
        find(stage.panels) { it.isClickable && (it.contentDescription == label || (it as? TextView)?.text == label) }
            ?: find(stage.panels) { it.isClickable && it != stage.panels.getChildAt(0) && find(it) { text -> (text as? TextView)?.text == label } != null }

    private fun press(label: String) {
        labelled(label)!!.performClick()
        settle(1_000)
    }

    private fun exactly(size: Int) = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)
    private fun activity(): Activity = controller!!.get()
    private fun keepsScreenOn() = activity().window.attributes.flags and FLAG_KEEP_SCREEN_ON != 0

    private fun photo(file: File, color: Int) {
        file.parentFile!!.mkdirs()
        val image = Bitmap.createBitmap(1600, 1000, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        file.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 95, it) }
    }

    private fun assertColor(message: String, expected: Int) {
        val image = Bitmap.createBitmap(stage.width, stage.height, Bitmap.Config.ARGB_8888)
        stage.draw(android.graphics.Canvas(image))
        val actual = image.getPixel(stage.width / 2, stage.height / 2)
        val close = listOf(Color::red, Color::green, Color::blue).all { channel -> kotlin.math.abs(channel(actual) - channel(expected)) < 12 }
        assertTrue("$message : attendu %08X, obtenu %08X".format(expected, actual), close)
    }
}
