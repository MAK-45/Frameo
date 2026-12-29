package io.github.mak45.cadre

import io.github.mak45.cadre.config.Choice
import io.github.mak45.cadre.config.Config
import io.github.mak45.cadre.config.ConfigStore
import io.github.mak45.cadre.config.GROUPS
import io.github.mak45.cadre.config.Option
import io.github.mak45.cadre.config.Schema
import io.github.mak45.cadre.config.Screen
import io.github.mak45.cadre.config.ScreenKind
import io.github.mak45.cadre.config.Text
import io.github.mak45.cadre.config.Time
import io.github.mak45.cadre.config.Toggle
import io.github.mak45.cadre.config.Url
import io.github.mak45.cadre.config.Values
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
    fun `une valeur absente d'un ecran connu garde la sienne`() {
        val before = config.merge(json("""{"screens":[{"type":"web","id":"web-1","url":"http://nas:3000"},{"type":"clock","id":"clock-1"}]}"""))
        val after = before.merge(json("""{"screens":[{"type":"web","id":"web-1","name":"Maison"},{"type":"clock","id":"clock-1"}]}"""))
        assertEquals("Maison", after.screens.first().name)
        assertEquals("http://nas:3000", after.screens.first().values.text("url"))
        assertEquals("60", before.merge(config.toJson()).screen("clock-1")!!.values.text("seconds"))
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
    fun `un ecran de passage retient ce qu'il y avait avant lui`() {
        val clock = config.merge(json("""{"pinned":"clock-1"}"""))
        val trains = clock.merge(clock.add("trains"))
        assertEquals("trains-1", trains.pinned)
        assertEquals("clock-1", trains.before)
        val back = trains.merge(trains.add("trains"))
        assertEquals("de l'aller au retour, on n'a pas bougé", "trains-2" to "clock-1", back.pinned to back.before)
        assertEquals("rien à retenir d'un écran ordinaire", "", back.merge(json("""{"pinned":"photos-1"}""")).before)
        assertEquals("supprimé entre-temps", "", back.merge(json("""{"screens":[{"id":"trains-2","type":"trains"}]}""")).before)
        assertEquals("d'autres réglages n'y changent rien", "clock-1", back.merge(json("""{"display":{"brightness":40}}""")).before)
        assertEquals("ni sa propre durée", "clock-1", back.merge(back.change("trains-2", "stay", "0")).before)
    }

    @Test
    fun `apres une coupure de courant, un ecran de passage laisse sa place`() {
        val file = File(folder.root, "reglages.json")
        store(file).run {
            update(json("""{"pinned":"clock-1"}"""))
            update { it.add("trains") }
            assertEquals("trains-1", current.pinned)
        }
        assertEquals("clock-1", store(file).current.pinned)
        store(file).run {
            update { it.change("trains-1", "stay", "0") }
            update(json("""{"pinned":"trains-1"}"""))
        }
        assertEquals("sans limite, il revient comme les autres", "trains-1", store(file).current.pinned)
    }

    @Test
    fun `un ecran de passage ne defile pas tant qu'on ne le demande pas`() {
        val trains = config.merge(config.add("trains")).screen("trains-1")!!
        assertFalse(trains.enabled)
        assertEquals(20 * 60_000L, trains.stay)
        assertTrue(config.screens.all { it.enabled && it.stay == null })
    }

    @Test
    fun `une mise a jour sort les trains du defilement, sauf si on les y remet`() {
        val saved = """"screens":[{"id":"clock-1","type":"clock","enabled":true},{"id":"trains-1","type":"trains","enabled":true,"name":"Aller"}]"""
        val file = File(folder.root, "reglages.json").apply { writeText("""{"version":1,"pinned":"trains-1",$saved}""") }
        val updated = store(file)
        assertEquals(listOf(true, false), updated.current.screens.map { it.enabled })
        assertEquals("le reste est gardé", "Aller", updated.current.screen("trains-1")!!.name)
        updated.update { it.change("trains-1", "enabled", true) }
        assertEquals(listOf(true, true), store(file).current.screens.map { it.enabled })
    }

    @Test
    fun `une mise a jour reunit les trains ajoutes deux fois, sans perdre la cle`() {
        val file = File(folder.root, "reglages.json")
        fun saved(first: String, second: String): Config {
            val screens = """[{"id":"trains-1","type":"trains"$first},{"id":"clock-1","type":"clock"},{"id":"trains-2","type":"trains"$second}]"""
            file.writeText("""{"version":2,"pinned":"trains-2","before":"clock-1","screens":$screens}""")
            return store(file).current
        }
        val joined = saved("", ""","key":"abc","stay":"0"""")
        assertEquals("le premier garde sa place", listOf("trains-1", "clock-1"), joined.screens.map { it.id })
        assertEquals("celui qui avait la clé la lui donne", "abc", joined.screen("trains-1")!!.values.text("key"))
        assertEquals("sans limite : il était à l'écran, il y reste", "trains-1" to "clock-1", joined.pinned to joined.before)

        val named = saved(""","key":"abc","stay":"45","name":"Aller"""", "")
        assertEquals(listOf("Aller", "Horloge"), named.screens.map { it.name })
        assertEquals("ce que le second n'a pas ne lui enlève rien", "abc", named.screen("trains-1")!!.values.text("key"))
        assertEquals(45 * 60_000L, named.screen("trains-1")!!.stay)
        assertEquals("après un redémarrage, l'écran d'avant revient", "clock-1", named.pinned)

        assertEquals("le retour n'est pas un doublon", 3, saved("", ""","from":"paris"""").screens.size)
        assertEquals("deux noms non plus", 3, saved(""","name":"Matin"""", ""","name":"Soir"""").screens.size)
    }

    @Test
    fun `deux ecrans de meme nom se distinguent dans les menus`() {
        val pair = config.merge(json("""{"screens":[{"type":"trains"},{"type":"trains","from":"paris"},{"type":"clock"}]}"""))
        assertEquals(listOf("Argenteuil", "Paris", ""), pair.screens.map(pair::distinction))
        val named = pair.merge(pair.change("trains-2", "name", "Retour"))
        assertEquals("leur nom suffit", listOf("", "", ""), named.screens.map(named::distinction))
    }

    @Test
    fun `des horloges identiques, ou des trains ajoutes deux fois expres, restent`() {
        val file = File(folder.root, "reglages.json")
        file.writeText("""{"version":2,"screens":[{"type":"clock"},{"type":"photos"},{"type":"clock"},{"type":"trains"}]}""")
        assertEquals("l'horloge revient entre deux photos", 4, store(file).current.screens.size)
        store(file).update { it.add("trains") }
        assertEquals(listOf("trains-1", "trains-2"), store(file).current.screens.takeLast(2).map { it.id })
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
    fun `un reglage cache garde sa valeur et revient avec sa condition`() {
        val mood = Toggle("dark", "Sombre", true).onlyIf("face", listOf("solid"))
        val fields = listOf(faces, mood)
        val solid = Values(fields, json("""{"face":"solid","dark":false}"""))
        assertTrue(solid.shows(mood) && solid.shows(faces))
        val flat = solid.merge(json("""{"face":"flat"}"""))
        assertFalse(flat.shows(mood))
        assertFalse("sa valeur est gardée", flat.on("dark"))
    }

    @Test
    fun `un reglage peut dependre d'un interrupteur, et se cache avec celui dont il depend`() {
        val night = GROUPS.first { it.id == "night" }.fields
        fun shown(change: String) = config.merge(json("""{"night":{$change}}"""))["night"].let { values -> night.filter(values::shows).map { it.key } }
        assertEquals("éteint : rien d'autre à régler", listOf("idle", "enabled"), shown(""""enabled":false,"weekend":"other""""))
        assertEquals(listOf("idle", "enabled", "from", "to", "weekend", "mode"), shown(""""enabled":true"""))
        assertEquals(
            listOf("idle", "enabled", "from", "to", "weekend", "fromWeekend", "toWeekend", "mode"),
            shown(""""enabled":true,"weekend":"other""""),
        )
    }

    @Test
    fun `une condition impossible est refusee des le lancement`() {
        for ((key, value) in listOf("visage" to "solid", "face" to "solide", "date" to "oui", "title" to "x")) {
            val fields = listOf(faces, Toggle("date", "Date", true), Text("title", "Titre"), Toggle("dark", "Sombre", true).onlyIf(key, listOf(value)))
            val error = assertThrows(IllegalArgumentException::class.java) { ScreenKind("clock", "Horloge", "", fields) }
            assertTrue(error.message, "dark" in error.message!!)
        }
    }

    @Test
    fun `une galerie se parcourt en boucle`() {
        val kind = ScreenKind("clock", "Horloge", "", listOf(Toggle("date", "Date", true), faces))
        assertSame(faces, kind.gallery)
        assertEquals("solid", faces.neighbor("flat", 1).value)
        assertEquals("flat", faces.neighbor("solid", 1).value)
        assertEquals("solid", faces.neighbor("flat", -1).value)
        assertNull("un choix sans image n'est pas une galerie", testSchema.kind("web")!!.gallery)
    }

    @Test
    fun `le telephone recoit images, couleurs, conditions et pictogrammes`() {
        val color = Choice("color", "Couleur", listOf(Option("amber", "Ambre", color = 0xFFFFB454.toInt())), "amber")
        val fields = listOf(faces, color.onlyIf("face", listOf("solid")))
        val described = Schema(GROUPS, listOf(ScreenKind("clock", "Horloge", "", fields, icon = "M0 0 L1 1"))).describe()
        val clock = described.getJSONArray("screenTypes").getJSONObject(0)
        assertEquals("M0 0 L1 1", clock.getString("icon"))
        val settings = clock.getJSONArray("fields").let { list -> List(list.length()) { list.getJSONObject(it) } }
        val face = settings.first { it.getString("key") == "face" }.getJSONArray("options").getJSONObject(1)
        assertEquals("relief.jpg", face.getString("image"))
        assertFalse(face.has("color"))
        val amber = settings.first { it.getString("key") == "color" }
        assertEquals("#FFB454", amber.getJSONArray("options").getJSONObject(0).getString("color"))
        assertEquals("face", amber.getJSONObject("onlyIf").getString("key"))
        assertEquals("""["solid"]""", amber.getJSONObject("onlyIf").getJSONArray("values").toString())
    }

    @Test
    fun `changer un reglage d'un ecran laisse les autres en place`() {
        val store = store(File(folder.root, "reglages.json"))
        store.update { it.change("clock-1", "name", "Salon") }
        assertEquals(listOf("Photos", "Salon", "Météo"), store.current.screens.map { it.name })
        assertEquals("60", store.current.screen("clock-1")!!.values.text("seconds"))
        val before = store.current
        assertSame("un écran disparu entre-temps ne change rien", before, store.update { it.change("clock-9", "name", "?") })
    }

    @Test
    fun `un ecran ajoute depuis le menu est affiche aussitot`() {
        val added = config.merge(config.add("web"))
        assertEquals("web-1", added.pinned)
        assertEquals("web", added.screens.last().kind.id)
        assertEquals("clock-2", config.merge(config.add("clock")).pinned)
        val full = config.merge(JSONObject().put("screens", JSONArray().also { list -> repeat(50) { list.put(json("""{"type":"clock"}""")) } }))
        assertSame("liste pleine : rien ne change", full, full.merge(full.add("web")))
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

    private val faces = Choice("face", "Cadran", listOf(Option("flat", "Plat", "plat.jpg"), Option("solid", "Relief", "relief.jpg")), "flat")

    private fun store(file: File) = ConfigStore(file, testSchema, defaultConfig())
}

internal fun json(text: String) = JSONObject(text)

/** Mêmes types d'écran que l'appli, réduits à ce dont les tests ont besoin. */
internal val testSchema = Schema(
    GROUPS,
    listOf(
        ScreenKind("photos", "Photos", "", emptyList()),
        ScreenKind("clock", "Horloge", "", emptyList()),
        ScreenKind("weather", "Météo", "", emptyList()),
        ScreenKind("web", "Page web", "", listOf(Url("url", "Adresse"))),
        ScreenKind(
            "trains", "Trains", "",
            listOf(Choice("from", "Départ", listOf(Option("argenteuil", "Argenteuil"), Option("paris", "Paris")), "argenteuil"), Text("key", "Clé")) +
                Screen.PASSING,
        ),
    ),
)
