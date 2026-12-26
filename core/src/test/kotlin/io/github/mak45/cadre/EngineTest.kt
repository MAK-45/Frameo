package io.github.mak45.cadre

import io.github.mak45.cadre.config.Config
import io.github.mak45.cadre.config.defaultConfig
import io.github.mak45.cadre.engine.NightPolicy
import io.github.mak45.cadre.engine.Playlist
import io.github.mak45.cadre.engine.ScreenMode
import io.github.mak45.cadre.system.StartGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Calendar
import java.util.TimeZone

class EngineTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val config = Config.parse(testSchema, defaultConfig())
    private val everything = Playlist { true }
    private val withoutPhotos = Playlist { it.kind.id != "photos" }

    @Test
    fun `les ecrans defilent en boucle dans les deux sens`() {
        assertEquals("photos-1", everything.choose(config, null)?.id)
        assertEquals("clock-1", everything.step(config, "photos-1", 1)?.id)
        assertEquals("photos-1", everything.step(config, "weather-1", 1)?.id)
        assertEquals("weather-1", everything.step(config, "photos-1", -1)?.id)
    }

    @Test
    fun `un ecran sans contenu est saute`() {
        assertEquals("clock-1", withoutPhotos.choose(config, null)?.id)
        assertEquals("clock-1", withoutPhotos.step(config, "weather-1", 1)?.id)
        assertEquals("la carte vient d'être retirée", "clock-1", withoutPhotos.choose(config, "photos-1")?.id)
    }

    @Test
    fun `un ecran epingle reste affiche meme sans contenu`() {
        val pinned = config.merge(json("""{"pinned":"photos-1"}"""))
        assertEquals("photos-1", withoutPhotos.choose(pinned, "clock-1")?.id)
        assertFalse(withoutPhotos.rotates(pinned))
    }

    @Test
    fun `rien ne defile quand un seul ecran convient`() {
        assertTrue(everything.rotates(config))
        assertFalse(Playlist { it.kind.id == "clock" }.rotates(config))
        assertEquals("photos-1", Playlist { false }.choose(config, null)?.id)
        assertNull(everything.choose(config.merge(json("""{"screens":[]}""")), null))
    }

    @Test
    fun `la nuit passe minuit`() {
        val night = night("23:00", "07:00")
        assertEquals(ScreenMode.DAY, night.modeAt(at(22, 59), 0))
        assertEquals(ScreenMode.NIGHT_OFF, night.modeAt(at(23, 0), 0))
        assertEquals(ScreenMode.NIGHT_OFF, night.modeAt(at(3, 0), 0))
        assertEquals(ScreenMode.DAY, night.modeAt(at(7, 0), 0))
    }

    @Test
    fun `la nuit peut aussi tenir dans la meme journee`() {
        val nap = night("13:00", "15:00", mode = "clock")
        assertEquals(ScreenMode.DAY, nap.modeAt(at(12, 0), 0))
        assertEquals(ScreenMode.NIGHT_CLOCK, nap.modeAt(at(14, 0), 0))
        assertEquals(ScreenMode.DAY, nap.modeAt(at(23, 0), 0))
    }

    @Test
    fun `toucher l'ecran la nuit le garde allume un moment`() {
        val night = night("23:00", "07:00")
        assertEquals(ScreenMode.DAY, night.modeAt(at(2, 0), awakeUntil = at(2, 1)))
        assertEquals(ScreenMode.NIGHT_OFF, night.modeAt(at(2, 1), awakeUntil = at(2, 1)))
    }

    @Test
    fun `le prochain changement est le debut ou la fin de la nuit`() {
        val night = night("23:00", "07:00")
        assertEquals(at(23, 0), night.nextChange(at(12, 0)))
        assertEquals(at(7, 0) + DAY, night.nextChange(at(23, 0)))
        assertNull(NightPolicy(config["night"], PARIS).nextChange(at(12, 0)))
    }

    @Test
    fun `le reveil n'est programme que pour le matin`() {
        val night = night("23:00", "07:00")
        assertNull("le soir, un écran éteint à la main doit le rester", night.endOfNight(at(12, 0)))
        assertEquals(at(7, 0) + DAY, night.endOfNight(at(23, 0)))
        assertEquals(at(7, 0), night.endOfNight(at(3, 0)))
    }

    @Test
    fun `la fin de la nuit tombe juste malgre le changement d'heure`() {
        // Nuit du 28 au 29 mars 2026 : à 2 h il est 3 h, la nuit de 23 h à 7 h ne dure que 7 h.
        val start = moment(2026, Calendar.MARCH, 28, 23, 0)
        assertEquals(start + 7 * 3_600_000L, night("23:00", "07:00").nextChange(start))
    }

    @Test
    fun `des demarrages en boucle declenchent le mode sans echec`() {
        val file = File(folder.root, "demarrages")
        val starts = (0 until StartGuard.LIMIT).map { StartGuard(file).registerStart(1_000_000L + it * 10_000) }
        assertEquals(List(StartGuard.LIMIT - 1) { false } + true, starts)
        StartGuard(file).clear()
        assertFalse(StartGuard(file).registerStart(1_100_000))
    }

    @Test
    fun `des demarrages espaces sont normaux`() {
        val guard = StartGuard(File(folder.root, "demarrages"))
        assertTrue((0..10L).none { guard.registerStart(it * StartGuard.WINDOW_MS) })
    }

    private fun night(from: String, to: String, mode: String = "off") = NightPolicy(
        config.merge(json("""{"night":{"enabled":true,"from":"$from","to":"$to","mode":"$mode"}}"""))["night"], PARIS,
    )

    private fun at(hour: Int, minute: Int) = moment(2026, Calendar.JANUARY, 10, hour, minute)

    private fun moment(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance(PARIS).apply { clear(); set(year, month, day, hour, minute) }.timeInMillis

    private companion object {
        val PARIS: TimeZone = TimeZone.getTimeZone("Europe/Paris")
        const val DAY = 86_400_000L
    }
}
