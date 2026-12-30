package io.github.mak45.cadre

import io.github.mak45.cadre.shape.HourLayout
import io.github.mak45.cadre.shape.Noise
import io.github.mak45.cadre.shape.Snow
import io.github.mak45.cadre.shape.Stroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

/** Les chiffres écrits d'un seul trait, par la guirlande et par le lutin, et la neige où il marche. */
class StrokeTest {
    @Test
    fun `chaque chiffre tient dans sa case, touche le bas et se parcourt a vitesse constante`() {
        assertEquals(10, Stroke.DIGITS.size)
        Stroke.DIGITS.forEachIndexed { digit, stroke ->
            val step = stroke.length / 50
            for (i in 0 until 50) {
                val x = stroke.x(i / 50f)
                val y = stroke.y(i / 50f)
                assertTrue("$digit sort de sa case : $x, $y", x in 0f..Stroke.WIDTH && y in 0f..Stroke.HEIGHT)
                val gap = hypot(stroke.x((i + 1) / 50f) - x, stroke.y((i + 1) / 50f) - y)
                assertTrue("$digit : pas de $gap au lieu de $step", gap <= step * 1.05f)
            }
            assertTrue("$digit touche le bas", stroke.foot in 0f..Stroke.WIDTH)
        }
    }

    @Test
    fun `les quatre chiffres tiennent a l'ecran sans se toucher, en paysage et en portrait`() {
        for ((width, height) in listOf(1280f to 800f, 800f to 1280f, 1024f to 600f, 800f to 800f)) for (date in listOf(true, false)) {
            val layout = HourLayout(width, height, date)
            for (i in 0..3) {
                assertTrue(layout.x(i) > 0 && layout.x(i) + Stroke.WIDTH * layout.scale < width)
                assertTrue(layout.y(i) > 0 && layout.y(i) + Stroke.HEIGHT * layout.scale < height * if (date) 0.9f else 1f)
            }
            assertTrue(layout.x(1) >= layout.x(0) + Stroke.WIDTH * layout.scale)
        }
    }

    @Test
    fun `le grain de la neige se repete sans raccord et une empreinte s'efface sur ses bords`() {
        val noise = Noise(1)
        assertEquals(noise.at(0.5f, 3f, 3), noise.at(0.5f + Noise.PERIOD, 3f, 3), 1e-3f)
        val size = 60
        val print = Snow.footprint(size, 0.4f)
        assertEquals(size * size, print.size)
        assertEquals("transparent au bord", 0, print[0] ushr 24)
        assertTrue("creux visible au milieu", print[(size / 2) * size + size / 2 + 4] ushr 24 > 100)
    }
}
