package io.github.mak45.cadre

import io.github.mak45.cadre.update.Release
import io.github.mak45.cadre.update.Releases
import io.github.mak45.cadre.update.UpdateState
import io.github.mak45.cadre.update.UpdateStep
import io.github.mak45.cadre.update.UpdateTrouble
import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.TimeZone

class UpdateTest {
    @Test
    fun `la description d'une version donne son numero, sa taille et ce qu'elle apporte`() {
        val release = Releases.parse(json("""{"code":$NEW,"size":290000,"changes":["Montre les trains","Corrige la météo"]}"""))
        assertEquals(Release(NEW, 290_000, listOf("Montre les trains", "Corrige la météo")), release)
        assertEquals("https://exemple/latest/download/version.json", Releases.latestUrl("https://exemple"))
        assertEquals("https://exemple/download/v$NEW/cadre.apk", Releases.apkUrl("https://exemple", release))
    }

    @Test
    fun `une description abimee ou demesuree est refusee`() {
        val broken = listOf(
            """{}""", """{"code":"bientôt","size":290000}""", """{"code":$NEW}""", """{"code":12,"size":290000}""",
            """{"code":$NEW,"size":0}""", """{"code":$NEW,"size":900000000}""",
        )
        for (text in broken) assertThrows(text, JSONException::class.java) { Releases.parse(json(text)) }
    }

    @Test
    fun `la liste des changements reste courte et lisible, meme si elle est absente ou bizarre`() {
        assertEquals(emptyList<String>(), Releases.parse(json("""{"code":$NEW,"size":1}""")).changes)
        val long = List(40) { "\"$it ${"x".repeat(300)}\"" }.joinToString(",", prefix = """" ","a\nb",""")
        val changes = Releases.parse(json("""{"code":$NEW,"size":1,"changes":[$long]}""")).changes
        assertEquals("ab", changes.first())
        assertTrue(changes.size <= 12 && changes.all { it.length <= 120 })
    }

    @Test
    fun `une version porte la date de son dernier commit`() {
        val now = instant("2026-12-28T20:00:00Z")
        assertEquals("version du 28 décembre à 09:12", Releases.name(code("2026-12-28T08:12:07Z"), PARIS, now))
        assertEquals("version du 1er janvier 2027 à 00:05", Releases.name(code("2026-12-31T23:05:00Z"), PARIS, now))
        assertEquals("l'heure du cadre, pas celle de Paris", "version du 27 décembre à 22:12", Releases.name(NEW, TimeZone.getTimeZone("Pacific/Tahiti"), now))
        assertEquals("version compilée sans Git", Releases.name(1, PARIS, now))
    }

    @Test
    fun `seule une version plus recente attend d'etre installee`() {
        assertNull("pas encore cherché", UpdateState(OLD).waiting)
        assertNull("celle qui tourne", UpdateState(OLD, latest = release(OLD)).waiting)
        assertNull("une plus ancienne, si le projet est revenu en arrière", UpdateState(NEW, latest = release(OLD)).waiting)
        assertEquals(NEW, UpdateState(OLD, latest = release(NEW)).waiting?.code)
        assertEquals("compilée sans Git", NEW, UpdateState(1, latest = release(NEW)).waiting?.code)
    }

    @Test
    fun `l'etat se dit en une phrase`() {
        val searched = UpdateState(OLD, latest = release(OLD), searchedAt = instant("2026-12-28T13:52:30Z"))
        assertEquals("C'est la plus récente. Dernière recherche à 14:52.", searched.status(PARIS))
        assertEquals("Téléchargement…", searched.copy(step = UpdateStep.DOWNLOADING).status(PARIS))
        assertEquals("", UpdateState(OLD).status(PARIS))
        assertEquals("la version qui attend se présente elle-même", "", searched.copy(latest = release(NEW)).status(PARIS))
    }

    @Test
    fun `le telephone recoit la version installee, celle qui attend et comment l'installer`() {
        val now = instant("2026-12-28T20:00:00Z")
        val upToDate = UpdateState(OLD, latest = release(OLD), searchedAt = now).describe(alone = false, trusted = false, zone = PARIS, now = now)
        assertEquals("version du 27 décembre à 13:30", upToDate.getString("version"))
        assertTrue(upToDate.isNull("waiting"))
        assertTrue("autant le savoir avant la prochaine", "automatiser" in upToDate.getString("hint"))

        val waiting = UpdateState(OLD, latest = release(NEW), trouble = UpdateTrouble.STORAGE)
        val described = waiting.describe(alone = false, trusted = false, zone = PARIS, now = now)
        assertEquals("version du 28 décembre à 09:12", described.getString("waiting"))
        assertEquals("Montre les trains", described.getJSONArray("changes").getString(0))
        assertEquals("Il n'y a plus de place dans la mémoire interne du cadre.", described.getString("trouble"))
        assertFalse(described.getBoolean("busy"))
        assertTrue("toute seule" in waiting.hint(alone = true, trusted = true))
        assertEquals("un appui suffit", "", waiting.hint(alone = false, trusted = true))
    }

    private fun release(code: Int) = Release(code, 290_000, listOf("Montre les trains"))
    private fun instant(text: String) = Instant.parse(text).toEpochMilli()
    private fun code(text: String) = (instant(text) / 10_000).toInt()

    private companion object {
        val PARIS: TimeZone = TimeZone.getTimeZone("Europe/Paris")
        const val OLD = 179_837_463 // 27 décembre 2026 à 13:30
        const val NEW = 179_844_552 // 28 décembre 2026 à 09:12
    }
}
