package io.github.mak45.cadre

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.SystemClock
import android.view.View
import android.widget.TextView
import io.github.mak45.cadre.engine.ScreenMode
import io.github.mak45.cadre.remote.HttpServer
import io.github.mak45.cadre.remote.Response
import io.github.mak45.cadre.system.OwnerReceiver
import io.github.mak45.cadre.update.UpdateStep
import io.github.mak45.cadre.update.UpdateTrouble
import io.github.mak45.cadre.update.Updater
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSettings
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

/** Les mises à jour dans l'appli entière, face à un faux GitHub. Robolectric n'installe rien : les réponses d'Android sont jouées par [reply]. */
class UpdaterTest : FrameTest() {
    private val updater get() = app.updater

    /** Une version publiée un jour après celle qu'on teste. */
    private val next by lazy { maxOf(updater.state.installed, 179_837_463) + 8_640 }
    private var published: Int? = null
    private var broken: Response? = null
    private var apk = ByteArray(300_000)
    private val asked = CopyOnWriteArrayList<String>()
    private val downloads get() = asked.count { it.endsWith("cadre.apk") }

    private val server = HttpServer { request ->
        asked += request.path
        val code = published
        broken ?: when (request.path) {
            "/latest/download/version.json" -> code?.let { Response(200, "application/json", description(it).toByteArray()) }
            "/download/v$code/cadre.apk" -> Response(200, "application/octet-stream", apk)
            else -> null
        } ?: Response(404, "text/plain", "Not Found".toByteArray())
    }

    @Before
    fun prepare() {
        SystemClock.setCurrentTimeMillis(Instant.parse("2026-12-30T09:00:00Z").toEpochMilli())
        shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        server.start(18_400)
        updater.site = "http://127.0.0.1:${server.port}"
        published = next
    }

    @After
    fun stopServer() = server.stop()

    @Test
    fun `une nouvelle version s'annonce dans le menu, et s'installe si on repond oui a Android`() {
        ShadowSettings.setCanDrawOverlays(true)
        updater.follow()
        open()
        tap()
        assertNull("rien tant qu'on ne sait rien", says("Nouvelle version"))
        stage.panels.close()
        settle(60_000)
        assertEquals(next, updater.state.waiting?.code)
        tap()
        assertNotNull(says("Nouvelle version du "))
        Captures.save("menu-nouvelle-version") { stage.draw(it) }

        press("Installer")
        assertEquals(1, downloads)
        assertEquals(UpdateStep.INSTALLING, updater.state.step)
        reply(PackageInstaller.STATUS_PENDING_USER_ACTION, Intent("question"))
        val question = shadowOf(app).nextStartedActivity
        assertEquals("question", question.action)
        assertTrue("elle remplace une question d'avant, restée sans réponse", question.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK != 0)
        assertFalse(stage.panels.isOpen)
        assertEquals("Android demande ton accord, sur l'écran du cadre.", app.remote.state().getJSONObject("update").getString("status"))

        controller!!.pause().stop() // la question d'Android passe devant
        settle(2 * 60_000)
        assertNull(shadowOf(app).nextStartedActivity)
        settle(60_000)
        assertEquals("personne ne répond : le cadre revient", MainActivity::class.java.name, shadowOf(app).nextStartedActivity.component!!.className)
        controller!!.restart().start().resume()
        settle(1_500)
        assertFalse(updater.state.isBusy)

        val abandoned = lastSession()
        updater.install()
        updater.onAnswer(answer(abandoned, PackageInstaller.STATUS_FAILURE_ABORTED))
        assertEquals("la fin de l'essai d'avant n'arrête pas le nouveau", UpdateStep.DOWNLOADING, updater.state.step)
        settle(500)
        reply(PackageInstaller.STATUS_FAILURE_ABORTED)
        assertNull("répondre « Annuler » n'est pas une panne", updater.state.trouble)
        tap()
        assertNotNull("elle attend toujours", says("Nouvelle version du "))
    }

    @Test
    fun `apres un oui, le telephone sait que le cadre s'installe et va redemarrer`() {
        open()
        updater.search()
        settle(500)
        updater.install()
        settle(500)
        val android = shadowOf(app.packageManager.packageInstaller)
        reply(PackageInstaller.STATUS_PENDING_USER_ACTION, Intent("question"))
        android.setSessionProgress(lastSession(), 0.8f)
        settle(500)
        assertEquals("tout est reçu, mais personne n'a répondu", UpdateStep.CONFIRMING, updater.state.step)
        controller!!.pause().stop().restart().start().resume() // la question se referme
        android.setSessionProgress(lastSession(), 0.9f)
        settle(500)
        assertEquals("Installation… L'appli va redémarrer.", app.remote.state().getJSONObject("update").getString("status"))
        assertTrue(app.remote.state().getJSONObject("update").getBoolean("busy"))
    }

    @Test
    fun `proprietaire du cadre, l'appli s'installe seule des qu'il n'y a plus personne`() {
        own()
        updater.follow()
        open()
        settle(60_000)
        assertEquals(next, updater.state.waiting?.code)
        tap()
        assertTrue(stage.panels.isOpen)
        assertNull("rien à faire, donc rien à dire", says("Nouvelle version"))
        stage.panels.openSettings("update")
        settle(500)
        assertNotNull(says("Elle s'installera toute seule"))
        Captures.save("reglages-update-seule") { stage.draw(it) }
        stage.panels.close()
        settle(110_000)
        assertEquals("on vient d'y toucher", 0, downloads)
        settle(130_000)
        assertEquals(1, downloads)
        assertEquals(UpdateStep.INSTALLING, updater.state.step)
        assertNull("sans rien demander", shadowOf(app).nextStartedActivity)
    }

    @Test
    fun `une fois remplacee, l'appli repasse devant l'ecran d'accueil qu'Android a ressorti`() {
        app.sendBroadcast(Intent(Intent.ACTION_MY_PACKAGE_REPLACED).setPackage(app.packageName))
        settle(100)
        assertEquals(MainActivity::class.java.name, shadowOf(app).nextStartedActivity.component!!.className)
    }

    @Test
    fun `une version qui attendait s'installe des qu'on ne veut plus etre derange`() {
        updater.follow()
        open()
        settle(5 * 60_000)
        assertEquals(next, updater.state.waiting?.code)
        assertEquals("elle attend un appui", 0, downloads)
        own()
        OwnerReceiver().onEnabled(app, Intent())
        settle(70_000)
        assertEquals("sans attendre la prochaine recherche", 1, downloads)
    }

    @Test
    fun `une mise a jour ne rallume pas l'ecran noir`() {
        own()
        published = null
        configure("""{"night":{"idle":"30"}}""")
        updater.follow()
        open()
        settle(31 * 60_000)
        assertEquals(ScreenMode.BLACK, stage.shownMode)
        published = next
        settle(60 * 60_000)
        assertTrue(updater.installsAlone)
        assertEquals("elle attend que l'écran se rallume", 0, downloads)
        tap()
        settle(5 * 60_000)
        assertEquals(1, downloads)
    }

    @Test
    fun `une version refusee par Android n'est pas retentee sans fin, la suivante oui`() {
        own()
        updater.follow()
        open()
        settle(5 * 60_000)
        assertEquals(1, downloads)
        reply(PackageInstaller.STATUS_FAILURE_CONFLICT)
        assertEquals(UpdateTrouble.KEY, updater.state.trouble)
        settle(3 * 3_600_000)
        assertEquals(1, downloads)
        tap()
        assertNotNull("on peut encore insister à la main", says("Nouvelle version du "))
        stage.panels.close()

        val restarted = Updater(app).also { it.site = updater.site }
        restarted.follow()
        settle(10 * 60_000)
        assertEquals(next, restarted.state.waiting?.code)
        assertEquals("un redémarrage ne change rien", 1, downloads)

        published = next + 60
        settle(20 * 60_000)
        assertEquals(next + 60, updater.state.waiting?.code)
        assertTrue("$downloads", downloads >= 2)
    }

    @Test
    fun `ce qui empeche une mise a jour est explique`() {
        open()
        stage.panels.openSettings("update")
        fun searching(trouble: UpdateTrouble?) {
            press("Chercher maintenant")
            assertEquals(trouble, updater.state.trouble)
            trouble?.let { assertNotNull(it.message, says(it.message)) }
        }
        published = null
        searching(UpdateTrouble.NOTHING)
        broken = Response(500, "text/html", "<html>".toByteArray())
        searching(UpdateTrouble.SERVICE)
        broken = Response(200, "text/html", "<html>".toByteArray())
        searching(UpdateTrouble.SERVICE)
        broken = null
        published = updater.state.installed
        if (published!! > 1) {
            searching(null)
            assertNotNull(says("C'est la plus récente. Dernière recherche à "))
            Captures.save("reglages-update-a-jour") { stage.draw(it) }
        }
        published = next
        searching(null)
        Captures.save("reglages-update-nouvelle") { stage.draw(it) }

        apk = ByteArray(1_000) // coupé en route
        press("Installer")
        assertEquals(UpdateTrouble.SERVICE, updater.state.trouble)
        assertEquals("rien ne traîne", 0, app.packageManager.packageInstaller.mySessions.size)
        server.stop()
        searching(UpdateTrouble.OFFLINE)
        assertEquals("elle attend toujours", next, updater.state.waiting?.code)
        Captures.save("reglages-update-panne") { stage.draw(it) }
    }

    @Test
    fun `une installation perdue en route ne fait pas planter le cadre`() {
        open()
        updater.search()
        settle(500)
        updater.install()
        app.network.submit {}.get() // téléchargée, pas encore confiée à Android
        val installer = app.packageManager.packageInstaller
        installer.mySessions.forEach { installer.abandonSession(it.sessionId) }
        settle(500)
        assertEquals(UpdateTrouble.REFUSED, updater.state.trouble)
        assertFalse(updater.state.isBusy)
        updater.install()
        settle(500)
        assertEquals("un nouvel essai repart de zéro", UpdateStep.INSTALLING, updater.state.step)
    }

    @Test
    fun `le cadre ne cherche que si on le veut, et n'installe seul que si on le veut`() {
        own()
        configure("""{"update":{"mode":"off"}}""")
        updater.follow()
        open()
        settle(3_600_000)
        assertEquals(0, asked.size)
        configure("""{"update":{"mode":"ask"}}""")
        settle(3_600_000)
        assertEquals(next, updater.state.waiting?.code)
        assertTrue("${asked.size} recherches en une heure", asked.size in 4..5)
        assertEquals(0, downloads)
        configure("""{"update":{"mode":"auto"}}""")
        settle(3 * 60_000)
        assertEquals("il n'a pas besoin de chercher à nouveau", 1, downloads)
    }

    @Test
    fun `une version de mise au point ne se fait pas remplacer`() {
        open()
        settle(3_600_000)
        assertEquals(0, asked.size)
        assertTrue("mais on peut chercher à la main", app.remote.action("searchUpdate"))
        settle(1_000)
        assertEquals(next, updater.state.waiting?.code)
        assertTrue(app.remote.action("installUpdate"))
        settle(1_000)
        assertEquals(1, downloads)
    }

    /** Ce que fait `tools/cadre.mjs automatiser`. */
    private fun own() = shadowOf(app.getSystemService(DevicePolicyManager::class.java)).setDeviceOwner(ComponentName(app, OwnerReceiver::class.java))

    /** Android répond à la dernière demande d'installation. */
    private fun reply(status: Int, question: Intent? = null) {
        updater.onAnswer(answer(lastSession(), status).putExtra(Intent.EXTRA_INTENT, question))
        settle(500)
    }

    private fun answer(session: Int, status: Int) =
        Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, session).putExtra(PackageInstaller.EXTRA_STATUS, status)

    private fun lastSession() = app.packageManager.packageInstaller.mySessions.last().sessionId

    private fun says(text: String): View? = find(stage.panels) { it is TextView && text in it.text }

    private fun description(code: Int) =
        """{"code":$code,"size":300000,"changes":["Montre les prochains trains au réveil","Corrige la météo du soir"]}"""
}
