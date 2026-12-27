package io.github.mak45.cadre

import io.github.mak45.cadre.config.Config
import io.github.mak45.cadre.config.defaultConfig
import io.github.mak45.cadre.engine.Playlist
import io.github.mak45.cadre.engine.ScreenMode
import io.github.mak45.cadre.engine.SleepPolicy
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
    fun `quand l'ecran s'allume, le defilement commence par les photos`() {
        val clockFirst = config.merge(json("""{"screens":[{"id":"clock-1","type":"clock"},{"id":"photos-1","type":"photos"}]}"""))
        assertEquals("photos-1", everything.choose(clockFirst, null)?.id)
        assertEquals("ensuite, chacun son tour", "clock-1", everything.choose(clockFirst, "clock-1")?.id)
        assertEquals("sans photo à montrer", "clock-1", withoutPhotos.choose(clockFirst, null)?.id)
        val withoutThem = clockFirst.merge(clockFirst.change("photos-1", "enabled", false))
        assertEquals("hors du défilement", "clock-1", everything.choose(withoutThem, null)?.id)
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
    fun `apres un ecran de passage on retrouve les photos, ou le defilement s'il etait en cours`() {
        fun home(before: String, after: String = "photos", playlist: Playlist = everything): String {
            val usual = config.merge(json("""{"pinned":"$before"}"""))
            return playlist.home(usual.merge(usual.add("trains")).let { it.merge(it.change("trains-1", "after", after)) })
        }
        assertEquals("photos-1", home(before = "photos-1"))
        assertEquals("même si l'horloge était à l'écran", "photos-1", home(before = "clock-1"))
        assertEquals("le défilement reprend", "", home(before = ""))
        assertEquals("sans photo à montrer, mieux vaut l'horloge", "clock-1", home(before = "clock-1", playlist = withoutPhotos))
        assertEquals("clock-1", home(before = "clock-1", after = "before"))
        assertEquals("quelqu'un vient de choisir autre chose", "clock-1", everything.home(config.merge(json("""{"pinned":"clock-1"}"""))))
    }

    @Test
    fun `l'ecran s'eteint et se rallume a l'heure, meme en passant minuit`() {
        val night = policy("23:00", "07:00")
        assertEquals(ScreenMode.DAY, night.modeAt(at(22, 59), quiet = 5 * HOUR))
        assertEquals("noir, mais sensible au doigt", ScreenMode.BLACK, night.modeAt(at(23, 0), quiet = 5 * HOUR))
        assertEquals(ScreenMode.BLACK, night.modeAt(at(3, 0), quiet = 5 * HOUR))
        assertEquals(ScreenMode.DAY, night.modeAt(at(7, 0), quiet = 5 * HOUR))
        assertEquals(ScreenMode.NIGHT_OFF, policy("23:00", "07:00", """"mode":"deep"""").modeAt(at(3, 0), quiet = 5 * HOUR))
        assertEquals("rien n'est prévu", ScreenMode.DAY, SleepPolicy(config, PARIS).modeAt(at(3, 0), quiet = 5 * HOUR))
    }

    @Test
    fun `l'extinction peut aussi tenir dans la meme journee`() {
        val nap = policy("13:00", "15:00", """"mode":"clock"""")
        assertEquals(ScreenMode.DAY, nap.modeAt(at(12, 0), quiet = 5 * HOUR))
        assertEquals(ScreenMode.NIGHT_CLOCK, nap.modeAt(at(14, 0), quiet = 5 * HOUR))
        assertEquals(ScreenMode.DAY, nap.modeAt(at(23, 0), quiet = 5 * HOUR))
    }

    @Test
    fun `toucher l'ecran la nuit le garde allume deux minutes`() {
        val night = policy("23:00", "07:00")
        assertEquals(ScreenMode.DAY, night.modeAt(at(2, 0), quiet = 0))
        assertEquals("on y revient deux minutes après le doigt", 2 * MINUTE, night.nextChange(at(2, 0), quiet = 0))
        assertEquals(ScreenMode.BLACK, night.modeAt(at(2, 2), quiet = 2 * MINUTE))
    }

    @Test
    fun `le week-end a ses propres heures`() {
        val week = policy("23:00", "07:00", """"weekend":"other","fromWeekend":"00:30","toWeekend":"09:00"""")
        fun modeOn(day: Int, hour: Int, minute: Int = 0) = week.modeAt(moment(2026, Calendar.JANUARY, day, hour, minute), quiet = 5 * HOUR)
        // Le 9 janvier 2026 est un vendredi.
        assertEquals("jeudi soir", ScreenMode.BLACK, modeOn(8, 23))
        assertEquals("vendredi matin", ScreenMode.DAY, modeOn(9, 7))
        assertEquals("vendredi soir, on se couche plus tard", ScreenMode.DAY, modeOn(9, 23, 30))
        assertEquals(ScreenMode.BLACK, modeOn(10, 0, 30))
        assertEquals("samedi, grasse matinée", ScreenMode.BLACK, modeOn(10, 8, 59))
        assertEquals(ScreenMode.DAY, modeOn(10, 9))
        assertEquals("samedi soir", ScreenMode.DAY, modeOn(10, 23, 30))
        assertEquals("dimanche matin", ScreenMode.BLACK, modeOn(11, 8))
        assertEquals("dimanche soir, demain on se lève", ScreenMode.BLACK, modeOn(11, 23))
        assertEquals(ScreenMode.DAY, modeOn(12, 7))
        assertEquals("mêmes heures tant qu'on ne les a pas séparées", ScreenMode.BLACK, policy("23:00", "07:00").modeAt(at(23, 30), quiet = 5 * HOUR))
    }

    @Test
    fun `des heures egales ne coupent rien, et l'extinction suivante n'est pas oubliee`() {
        val week = policy("23:00", "07:00", """"weekend":"other","fromWeekend":"08:00","toWeekend":"08:00"""")
        val friday = moment(2026, Calendar.JANUARY, 9, 23, 30)
        assertEquals(ScreenMode.DAY, week.modeAt(friday, quiet = 5 * HOUR))
        assertEquals("dimanche à 23 h", 2 * DAY - 30 * MINUTE, week.nextChange(friday, quiet = 5 * HOUR))
    }

    @Test
    fun `le prochain changement est la prochaine heure prevue`() {
        val night = policy("23:00", "07:00")
        assertEquals(11 * HOUR, night.nextChange(at(12, 0), quiet = 5 * HOUR))
        assertEquals(8 * HOUR, night.nextChange(at(23, 0), quiet = 5 * HOUR))
        assertNull(SleepPolicy(config, PARIS).nextChange(at(12, 0), quiet = 0))
    }

    @Test
    fun `un ecran de passage reste le temps prevu, puis laisse place au noir jusqu'au prochain doigt`() {
        val visit = SleepPolicy(visiting(), PARIS)
        assertFalse(visit.isStayOver(quiet = 20 * MINUTE - 1))
        assertEquals("on y revient pile à la fin", 15 * MINUTE, visit.nextChange(at(7, 45), quiet = 5 * MINUTE))
        assertTrue(visit.isStayOver(quiet = 20 * MINUTE))

        val usual = SleepPolicy(config, PARIS) // les photos sont revenues, mais derrière un écran noir
        assertEquals(ScreenMode.BLACK, usual.modeAt(at(8, 5), quiet = 20 * MINUTE, dark = 0))
        assertEquals(ScreenMode.BLACK, usual.modeAt(at(19, 0), quiet = 11 * HOUR, dark = 11 * HOUR))
        assertNull("rien à surveiller : seul un doigt le rallume", usual.nextChange(at(19, 0), quiet = 11 * HOUR))
        assertEquals(ScreenMode.DAY, usual.modeAt(at(19, 0), quiet = 0, dark = null))
        assertFalse("un écran ordinaire reste", usual.isStayOver(quiet = 48 * HOUR))
        assertFalse("sans limite", SleepPolicy(visiting(""""stay":"0""""), PARIS).isStayOver(quiet = 48 * HOUR))
    }

    @Test
    fun `partir avant l'heure d'allumage montre les trains en pleine nuit`() {
        val early = SleepPolicy(visiting(night = """"enabled":true,"from":"23:00","to":"07:00""""), PARIS)
        assertEquals(ScreenMode.DAY, early.modeAt(at(5, 45), quiet = 0))
        assertEquals("pas seulement deux minutes", ScreenMode.DAY, early.modeAt(at(6, 0), quiet = 15 * MINUTE))
    }

    @Test
    fun `apres un depart, l'ecran se rallume quand meme a l'heure prevue`() {
        val night = policy("23:00", "07:00")
        assertEquals("parti à 8 h, noir à 19 h", ScreenMode.BLACK, night.modeAt(at(19, 0), quiet = 11 * HOUR, dark = 11 * HOUR))
        assertEquals("toute la nuit aussi", ScreenMode.BLACK, night.modeAt(at(3, 0), quiet = 19 * HOUR, dark = 19 * HOUR))
        assertEquals("le lendemain à 7 h", ScreenMode.DAY, night.modeAt(at(7, 0), quiet = 23 * HOUR, dark = 23 * HOUR))
        assertEquals(ScreenMode.DAY, night.modeAt(at(12, 0), quiet = 28 * HOUR, dark = 28 * HOUR))
    }

    @Test
    fun `sans personne depuis un moment, l'ecran s'eteint`() {
        val idle = SleepPolicy(config.merge(json("""{"night":{"idle":"60"}}""")), PARIS)
        assertEquals(ScreenMode.DAY, idle.modeAt(at(12, 0), quiet = 59 * MINUTE))
        assertEquals(MINUTE, idle.nextChange(at(12, 0), quiet = 59 * MINUTE))
        assertEquals(ScreenMode.BLACK, idle.modeAt(at(12, 0), quiet = 60 * MINUTE))
        assertNull(idle.nextChange(at(12, 0), quiet = 60 * MINUTE))

        val both = policy("23:00", "07:00", """"idle":"60"""")
        assertEquals("allumé à 7 h, on lui laisse son heure", ScreenMode.DAY, both.modeAt(at(7, 30), quiet = 12 * HOUR))
        assertEquals(30 * MINUTE, both.nextChange(at(7, 30), quiet = 12 * HOUR))
        assertEquals(ScreenMode.BLACK, both.modeAt(at(8, 0), quiet = 12 * HOUR))
    }

    @Test
    fun `le reveil n'est programme que pour le matin`() {
        val night = policy("23:00", "07:00")
        assertNull("le soir, un écran éteint à la main doit le rester", night.endOfNight(at(12, 0)))
        assertEquals(at(7, 0) + DAY, night.endOfNight(at(23, 0)))
        assertEquals(at(7, 0), night.endOfNight(at(3, 0)))
    }

    @Test
    fun `la fin de la nuit tombe juste malgre le changement d'heure`() {
        // Nuit du 28 au 29 mars 2026 : à 2 h il est 3 h, la nuit de 23 h à 7 h ne dure que 7 h.
        val start = moment(2026, Calendar.MARCH, 28, 23, 0)
        assertEquals(7 * HOUR, policy("23:00", "07:00").nextChange(start, quiet = 5 * HOUR))
        assertEquals(start + 7 * HOUR, policy("23:00", "07:00").endOfNight(start))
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
    fun `une mise a jour remet a zero le compte des plantages, sauf si l'horloge a recule entre-temps`() {
        val file = File(folder.root, "demarrages")
        fun crash() = repeat(StartGuard.LIMIT) { StartGuard(file).registerStart(1_000_000L + it * 10_000) }
        crash()
        assertTrue("la même version a planté quatre fois", StartGuard(file).registerStart(1_040_000, updatedAt = 900_000))
        assertFalse("la nouvelle a droit à sa chance", StartGuard(file).registerStart(1_050_000, updatedAt = 1_045_000))
        StartGuard(file).clear()
        crash()
        assertTrue("mise à jour « dans le futur »", StartGuard(file).registerStart(1_050_000, updatedAt = 9_000_000))
    }

    @Test
    fun `des demarrages espaces sont normaux`() {
        val guard = StartGuard(File(folder.root, "demarrages"))
        assertTrue((0..10L).none { guard.registerStart(it * StartGuard.WINDOW_MS) })
    }

    @Test
    fun `l'appli ne redemarre pour se mettre a jour que si personne ne s'en apercoit`() {
        val usual = SleepPolicy(config, PARIS)
        assertTrue(usual.canRestart(ScreenMode.DAY, quiet = 2 * MINUTE))
        assertFalse("quelqu'un vient d'y toucher", usual.canRestart(ScreenMode.DAY, quiet = MINUTE))
        for (dark in listOf(ScreenMode.BLACK, ScreenMode.NIGHT_CLOCK, ScreenMode.NIGHT_OFF)) {
            assertFalse("elle rallumerait l'écran : $dark", usual.canRestart(dark, quiet = 5 * HOUR))
        }
        assertFalse("quelqu'un lit les trains", SleepPolicy(visiting(), PARIS).canRestart(ScreenMode.DAY, quiet = 10 * MINUTE))
        assertTrue("les trains restent toujours affichés", SleepPolicy(visiting(""""stay":"0""""), PARIS).canRestart(ScreenMode.DAY, quiet = 10 * MINUTE))
    }

    /** Extinction à heures fixes. [more] complète les réglages du groupe. */
    private fun policy(from: String, to: String, more: String = """"mode":"off"""") =
        SleepPolicy(config.merge(json("""{"night":{"enabled":true,"from":"$from","to":"$to",$more}}""")), PARIS)

    /** Les trains viennent d'être choisis dans le menu. */
    private fun visiting(settings: String = """"stay":"20"""", night: String = """"enabled":false""") =
        config.merge(json("""{"night":{$night},"pinned":"t","screens":[{"id":"photos-1","type":"photos"},{"id":"t","type":"trains",$settings}]}"""))

    private fun at(hour: Int, minute: Int) = moment(2026, Calendar.JANUARY, 10, hour, minute)

    private fun moment(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance(PARIS).apply { clear(); set(year, month, day, hour, minute) }.timeInMillis

    private companion object {
        val PARIS: TimeZone = TimeZone.getTimeZone("Europe/Paris")
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
        const val DAY = 24 * HOUR
    }
}
