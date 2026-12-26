package io.github.mak45.cadre

import android.graphics.Color
import io.github.mak45.cadre.clock.CLOCK_FACES
import io.github.mak45.cadre.clock.ClockTime
import io.github.mak45.cadre.clock.FaceChoice
import io.github.mak45.cadre.clock.Look
import io.github.mak45.cadre.clock.SolidFace
import io.github.mak45.cadre.shape.Motion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Les horloges en relief, à blanc : ici OpenGL accepte tout et n'affiche rien. Ces tests voient les plantages et les
 * mouvements sans fin, pas la beauté : pour cela, il faut l'émulateur ou le cadre.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [27])
class SolidFaceTest {
    private val solid = CLOCK_FACES.filter { it.isSolid }
    private val sizes = listOf(1280 to 800, 800 to 1280, 640 to 400)

    @Test
    fun `chaque horloge en relief s'anime a minuit, puis ne bouge plus`() {
        for (choice in solid) for (seconds in listOf(false, true)) for ((width, height) in sizes) {
            val name = "${choice.label}, secondes : $seconds, $width × $height"
            val face = choice.open(Look(Color.WHITE, seconds, date = true), width, height)
            assertEquals("$name : immobile au départ", Motion.NONE, face.animate(IMAGE))
            face.show(midnight, now = false)
            var images = 0
            while (face.animate(IMAGE) != Motion.NONE) {
                face.draw()
                assertTrue("$name : bouge encore après 3 secondes", ++images < 90)
            }
            assertTrue("$name : le changement d'heure se voit", images > 10)
        }
    }

    @Test
    fun `en mouvement continu, une horloge en relief ne s'arrete jamais, meme si l'ecran tourne`() {
        for (choice in solid) {
            val face = choice.open(Look(Color.WHITE, seconds = true, date = false, bright = true, floating = true), 1280, 800)
            face.show(midnight, now = false)
            for (image in 0 until 300) {
                if (image == 100) face.resize(800, 1280)
                assertNotEquals(choice.label, Motion.NONE, face.animate(IMAGE))
                face.draw()
            }
        }
    }

    private val midnight = ClockTime(0, 0, 0, "Vendredi 1 janvier")

    /** Prête, comme sur le cadre : une seconde avant minuit, première image dessinée. */
    private fun FaceChoice.open(look: Look, width: Int, height: Int) = (create(look) as SolidFace).apply {
        create()
        resize(width, height)
        show(ClockTime(23, 59, 59, "Jeudi 31 décembre"), now = true)
        draw()
    }

    private companion object {
        /** Durée d'une image pendant un mouvement lent, en secondes. */
        const val IMAGE = 0.033f
    }
}
