package io.github.mak45.cadre

import io.github.mak45.cadre.config.Config
import io.github.mak45.cadre.config.ConfigStore
import io.github.mak45.cadre.config.GROUPS
import io.github.mak45.cadre.config.Schema
import io.github.mak45.cadre.config.ScreenKind
import io.github.mak45.cadre.config.Time
import io.github.mak45.cadre.config.Toggle
import io.github.mak45.cadre.config.Url
import io.github.mak45.cadre.config.defaultConfig
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ConfigTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val config = Config.parse(testSchema, defaultConfig())

    @Test
    fun `les reglages par defaut font defiler photos, horloge et meteo`() {
        assertEquals(listOf("photos", "clock", "weather"), config.screens.map { it.kind.id })
        assertTrue(config.screens.all { it.enabled })
        assertEquals(80, config["display"].int("brightness"))
    }

    @Test
    fun `une modification partielle ne touche pas au reste`() {
        val changed = config.merge(json("""{"night":{"enabled":true},"display":{"brightness":40}}"""))
        assertTrue(changed["night"].on("enabled"))
        assertEquals("23:00", changed["night"].text("from"))
        assertEquals(40, changed["display"].int("brightness"))
        assertEquals(config.screens, changed.screens)
        assertEquals(config.revision + 1, changed.revision)
    }

    @Test
    fun `une valeur invalide est ignoree au lieu de reinitialiser le reglage`() {
        val before = config.merge(json("""{"night":{"from":"21:30"},"display":{"brightness":40}}"""))
        val after = before.merge(
            json("""{"night":{"from":"25:99","enabled":"oui"},"display":{"brightness":"beaucoup","orientation":null}}"""),
        )
        assertEquals("21:30", after["night"].text("from"))
        assertFalse(after["night"].on("enabled"))
        assertEquals(40, after["display"].int("brightness"))
    }

    @Test
    fun `les nombres sont ramenes dans leurs bornes`() {
        assertEquals(100, config.merge(json("""{"display":{"brightness":900}}"""))["display"].int("brightness"))
        assertEquals(5, config.merge(json("""{"display":{"brightness":-3}}"""))["display"].int("brightness"))
    }

    @Test
    fun `une liste d'ecrans douteuse est nettoyee`() {
        val screens = config.merge(
            json(
                """{"screens":[{"type":"clock","id":"a"},{"type":"clock","id":"a"},{"type":"inconnu"},
                |"texte",{"type":"web","id":"../x","url":"192.168.1.20:3000"}]}""".trimMargin(),
            ),
        ).screens
        assertEquals(listOf("a", "clock-1", "x"), screens.map { it.id })
        assertEquals("http://192.168.1.20:3000", screens[2].values.text("url"))
    }

    @Test
    fun `une adresse refusee ne fait pas perdre l'ancienne`() {
        val before = config.merge(json("""{"screens":[{"type":"web","id":"web-1","url":"http://nas:3000","name":"Maison"}]}"""))
        val after = before.merge(json("""{"screens":[{"type":"web","id":"web-1","url":"javascript:alert(1)"}]}"""))
        assertEquals("http://nas:3000", after.screens.single().values.text("url"))
        assertEquals("Maison", after.screens.single().name)
        assertSame("rien n'a changé", before, after)
    }

    @Test
    fun `le nombre d'ecrans est limite`() {
        val many = JSONArray().also { list -> repeat(50) { list.put(json("""{"type":"clock"}""")) } }
        val screens = config.merge(JSONObject().put("screens", many)).screens
        assertEquals(Config.MAX_SCREENS, screens.size)
        assertEquals("identifiants uniques", Config.MAX_SCREENS, screens.map { it.id }.toSet().size)
    }

    @Test
    fun `l'ecran epingle doit exister`() {
        assertEquals("clock-1", config.merge(json("""{"pinned":"clock-1"}""")).pinned)
        assertEquals("", config.merge(json("""{"pinned":"disparu"}""")).pinned)
        val pinned = config.merge(json("""{"pinned":"clock-1"}"""))
        assertEquals("supprimer l'écran épinglé relance le défilement", "", pinned.merge(json("""{"screens":[]}""")).pinned)
    }

    @Test
    fun `seules les adresses http sont acceptees`() {
        val url = Url("url", "Adresse")
        assertEquals("https://exemple.fr/a?b=c", url.parse(" https://exemple.fr/a?b=c "))
        assertEquals("http://nas.local:8090/flux", url.parse("nas.local:8090/flux"))
        assertEquals("", url.parse(""))
        assertEquals("http://[fd00::1]:8090/", url.parse("http://[fd00::1]:8090/"))
        listOf(
            "javascript:alert(1)", "javascript://alert(1)", "file:///sdcard/x", "http://", "http://a b", "nas:abc", 12, null,
        ).forEach {
            assertNull("$it", url.parse(it))
        }
    }

    @Test
    fun `les heures sont validees`() {
        assertEquals(0, Time.minutes("00:00"))
        assertEquals(1439, Time.minutes("23:59"))
        listOf("24:00", "7:00", "ab:cd", "12h30", "", "-1:00").forEach { assertNull(it, Time.minutes(it)) }
    }

    @Test
    fun `une cle de reglage en double est refusee des le lancement`() {
        for (key in listOf("seconds", "name", "id", "couleur")) {
            val fields = listOf(Toggle("couleur", "Couleur", true), Toggle(key, "Doublon", false))
            val error = assertThrows(IllegalArgumentException::class.java) { ScreenKind("agenda", "Agenda", "", fields) }
            assertTrue(error.message, key in error.message!! && "agenda" in error.message!!)
        }
    }

    @Test
    fun `les reglages survivent a un redemarrage`() {
        val file = File(folder.root, "reglages.json")
        val pin = store(file).run {
            update(json("""{"weather":{"place":{"name":"Lyon","latitude":45.75,"longitude":4.85}}}"""))
            current["remote"].text("pin")
        }
        val reloaded = store(file).current
        assertEquals("Lyon", reloaded["weather"].place("place").name)
        assertEquals(45.75, reloaded["weather"].place("place").latitude, 0.0001)
        assertEquals("le code ne change pas tout seul", pin, reloaded["remote"].text("pin"))
        assertTrue(pin.length == 6)
    }

    @Test
    fun `un fichier de reglages abime ne bloque pas le demarrage`() {
        val file = File(folder.root, "reglages.json").apply { writeText("{\"screens\": [") }
        assertEquals(3, store(file).current.screens.size)
        assertTrue(File(file.path + ".illisible").exists())
    }

    @Test
    fun `les changements sont annonces`() {
        val store = store(File(folder.root, "reglages.json"))
        var seen: Config? = null
        store.addListener { seen = it }
        store.update(json("""{"pinned":"clock-1"}"""))
        assertEquals("clock-1", seen?.pinned)
        assertNotEquals(config.revision, seen?.revision)

        seen = null
        store.update(json("""{"pinned":"clock-1","display":{"brightness":"beaucoup"}}"""))
        assertNull("une modification sans effet ne réveille personne", seen)
    }

    private fun store(file: File) = ConfigStore(file, testSchema, defaultConfig())
}

internal fun json(text: String) = JSONObject(text)

/** Mêmes types d'écran que l'appli, réduits à ce dont les tests ont besoin. */
internal val testSchema = Schema(
    GROUPS,
    listOf(
        io.github.mak45.cadre.config.ScreenKind("photos", "Photos", "", emptyList()),
        io.github.mak45.cadre.config.ScreenKind("clock", "Horloge", "", emptyList()),
        io.github.mak45.cadre.config.ScreenKind("weather", "Météo", "", emptyList()),
        io.github.mak45.cadre.config.ScreenKind("web", "Page web", "", listOf(Url("url", "Adresse"))),
    ),
)
