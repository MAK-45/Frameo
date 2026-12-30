package io.github.mak45.cadre

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import io.github.mak45.cadre.clock.CLOCK_FACES
import io.github.mak45.cadre.clock.ClockFace
import io.github.mak45.cadre.clock.ClockTime
import io.github.mak45.cadre.clock.Look
import io.github.mak45.cadre.photos.PhotoDecoder
import io.github.mak45.cadre.scenes.TrainsView
import io.github.mak45.cadre.scenes.WeatherView
import io.github.mak45.cadre.trains.Timetable
import io.github.mak45.cadre.trains.Train
import io.github.mak45.cadre.trains.Trouble
import io.github.mak45.cadre.ui.OverlayView
import io.github.mak45.cadre.weather.Sky
import io.github.mak45.cadre.weather.WeatherIcon
import io.github.mak45.cadre.shape.Motion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.Calendar

/** Dessine ce que le cadre affiche, avec le vrai moteur graphique et la vraie police d'Android. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [27], qualifiers = "w1280dp-h800dp-land-mdpi", instrumentedPackages = ["io.github.mak45.cadre"])
class ScreenshotTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val app get() = RuntimeEnvironment.getApplication() as CadreApp

    @Test
    fun `tous les cadrans plats, a trois heures difficiles, en paysage et en portrait`() {
        val times = listOf(Triple(10, 8, 36), Triple(23, 59, 59), Triple(1, 11, 11))
        val accents = listOf(0xFFFFB454, 0xFF7CC7FF, 0xFFFF8A7A, 0xFF6EE7B7)
        CLOCK_FACES.forEachIndexed { i, choice ->
            for ((hour, minute, second) in times) {
                val time = ClockTime(hour, minute, second, "Mercredi 30 septembre")
                val name = "horloge-${choice.id}-%02d%02d".format(hour, minute)
                val look = Look(accents[i % accents.size].toInt(), seconds = hour != 1, date = true, lively = true)
                val face = choice.create(look) as? ClockFace ?: continue // les cadrans en relief demandent une puce graphique
                Captures.save("$name-paysage") { it.drawColor(Color.BLACK); face.draw(it, 1280f, 800f, time) }
                Captures.save("$name-portrait", 800, 1280) { it.drawColor(Color.BLACK); face.draw(it, 800f, 1280f, time) }
            }
        }
    }

    /** À assembler en film pour juger un mouvement : `ffmpeg -framerate 10 -i horloge-garland-film-%03d.png film.mp4`. */
    @Test
    fun `les cadrans de Noel, image par image pendant un changement d'heure`() {
        for (id in listOf("garland", "footprints")) for (lively in listOf(true, false)) {
            val face = CLOCK_FACES.first { it.id == id }.create(Look(Color.WHITE, seconds = false, date = true, lively = lively)) as ClockFace
            val screen = Bitmap.createBitmap(640, 400, Bitmap.Config.ARGB_8888)
            face.draw(Canvas(screen), 640f, 400f, ClockTime(19, 59, 59, "Jeudi 24 décembre"))
            assertEquals("$id : au repos au départ", if (lively) Motion.SLOW else Motion.NONE, face.motion)
            var moving = 0
            for (image in 0 until 125) {
                val time = ClockTime(20, 0, 0, "Jeudi 24 décembre")
                if (lively) Captures.save("horloge-$id-film-%03d".format(image), 640, 400) { face.draw(it, 640f, 400f, time) }
                else face.draw(Canvas(screen), 640f, 400f, time)
                if (face.motion != Motion.NONE) moving++
                ShadowSystemClock.advanceBy(Duration.ofMillis(100))
            }
            if (!lively) assertTrue("$id : bouge, puis s'arrête (${moving / 10f} s)", moving in 20..120)
            face.release()
            face.draw(Canvas(screen), 640f, 400f, ClockTime(20, 1, 0, "Jeudi 24 décembre"))
            face.release()
        }
    }

    @Test
    fun `la meteo, avec ou sans les heures`() {
        for (hours in listOf(true, false)) {
            val view = WeatherView(app, showHours = hours).apply { weather = sampleWeather() }
            Captures.save("meteo-${if (hours) "complete" else "jours"}-paysage", view)
            Captures.save("meteo-${if (hours) "complete" else "jours"}-portrait", view, 800, 1280)
        }
    }

    @Test
    fun `les trains, dans toutes les situations`() {
        val now = Instant.parse("2026-12-26T13:34:00Z").toEpochMilli()
        val stops = SAMPLE_STOPS
        fun save(
            name: String, vararg trains: Train, trouble: Trouble? = null, reason: String = "", at: Long = now, from: String = "Argenteuil",
        ) {
            val timetable = if (trains.isEmpty() && trouble != null) null else Timetable(now, trains.toList())
            val view = TrainsView(app, from, "Paris Saint-Lazare").apply { show(timetable, trouble, at, reason) }
            Captures.save("trains-$name-paysage", view)
            Captures.save("trains-$name-portrait", view, 800, 1280)
        }
        fun train(minutes: Int, stops: List<String> = emptyList()) = sampleTrain(now, minutes, stops)
        val usual = arrayOf(train(2, stops), train(3), train(17, stops), train(19), train(33, stops), train(47, stops), train(49))

        save("non-direct", *usual)
        save("direct", train(4), train(16, stops), train(18), train(32, stops))
        save(
            "retards", sampleTrain(now, 4, isCancelled = true), sampleTrain(now, 7, stops, late = 3), sampleTrain(now, 18, announcedLate = true),
            sampleTrain(now, 31, stops, platform = ""), sampleTrain(now, 33, late = 52),
        )
        save("sans-voie", sampleTrain(now, 15, stops.reversed(), platform = ""), sampleTrain(now, 26, platform = ""), train(30, stops))
        save("a-quai", sampleTrain(now, 0, isAtPlatform = true), train(2, stops))
        save("a-l-approche", train(0), train(0, stops))
        save("sans-nouvelles", *usual, trouble = Trouble.OFFLINE, at = now + 25 * 60_000)
        save("au-retour", *usual, at = now + 25 * 60_000)
        save("au-retour-le-soir", *usual, at = now + 300 * 60_000)
        save("supprimes", sampleTrain(now, 4, isCancelled = true), sampleTrain(now, 9, stops, isCancelled = true))
        save("aucun")
        save("bloque", trouble = Trouble.ROBOT, reason = "Erreur 403, référence 9b52ba2e6d5e9f1c-CDG")
        save("autorite-inconnue", trouble = Trouble.SECURITY, reason = "Autorité inconnue : Sectigo Public Server Authentication Root R46")
        val far = listOf("Éragny - Neuville", "Conflans-Sainte-Honorine", "Herblay", "La Frette - Montigny", "Cormeilles-en-Parisis") + stops
        save("noms-longs", train(12, far), train(42, far.take(2)), from = "Saint-Ouen-l'Aumône Quartier de l'Église")
    }

    @Test
    fun `tous les pictogrammes meteo`() {
        Captures.save("meteo-pictogrammes", 1280, 420) { canvas ->
            canvas.drawColor(Color.rgb(0x14, 0x1E, 0x30))
            val icon = WeatherIcon()
            Sky.values().forEachIndexed { i, sky ->
                icon.draw(canvas, sky, isDay = true, 90f + i * 157f, 110f, 150f)
                icon.draw(canvas, sky, isDay = false, 90f + i * 157f, 310f, 150f)
            }
        }
    }

    @Test
    fun `une photo remplit l'ecran, ou garde un fond flou si elle serait trop coupee`() {
        app.weather.latest = sampleWeather()
        val target = Bitmap.createBitmap(1280, 800, Bitmap.Config.ARGB_8888)
        for ((name, size) in mapOf("paysage" to (2400 to 1600), "portrait" to (1500 to 2000), "panorama" to (3000 to 700))) {
            val file = photo(name, size.first, size.second)
            assertTrue(PhotoDecoder.decodeInto(file, "auto", target))
            Captures.save("photo-$name") {
                it.drawBitmap(target, 0f, 0f, null)
                overlay().draw(it)
            }
            assertEquals("aucun coin laissé vide", 0xFF, Color.alpha(target.getPixel(2, 2)))
        }
    }

    @Test
    fun `une photo abimee est refusee sans planter`() {
        val target = Bitmap.createBitmap(64, 40, Bitmap.Config.ARGB_8888)
        val broken = folder.newFile("abimee.jpg").apply { writeBytes(byteArrayOf(-1, -40, -1, 0, 12, 34)) }
        assertFalse(PhotoDecoder.decodeInto(broken, "auto", target))
        val whole = photo("entiere.jpg", 1600, 1000)
        val cut = folder.newFile("coupee.jpg").apply { writeBytes(whole.readBytes().let { it.copyOf(it.size / 2) }) }
        assertTrue(PhotoDecoder.decodeInto(whole, "auto", target))
        assertFalse("sinon la moitié de l'écran serait noire", PhotoDecoder.decodeInto(cut, "auto", target))
        assertFalse(PhotoDecoder.decodeInto(File("absente.jpg"), "auto", target))
    }

    private fun overlay() = OverlayView(app, app).apply {
        android.os.SystemClock.setCurrentTimeMillis(
            Calendar.getInstance(app.zone).apply { set(2026, Calendar.DECEMBER, 25, 18, 7) }.timeInMillis,
        )
        app.weather.latest = sampleWeather()
        measure(1280 or (1 shl 30), 800 or (1 shl 30))
        layout(0, 0, 1280, 800)
    }

    /** Paysage de synthèse, assez détaillé pour juger du cadrage et des couleurs. */
    private fun photo(name: String, width: Int, height: Int): File {
        val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        val w = width.toFloat()
        val h = height.toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, 0f, h * 0.7f, Color.rgb(0x5B, 0x8F, 0xC9), Color.rgb(0xF6, 0xC9, 0x9A), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
        paint.color = Color.rgb(0xFF, 0xF1, 0xD0)
        canvas.drawCircle(w * 0.68f, h * 0.38f, minOf(w, h) * 0.08f, paint)
        listOf(0x7A8FA8 to 0.52f, 0x4F6B78 to 0.64f, 0x2F4A45 to 0.78f).forEachIndexed { i, (color, level) ->
            paint.color = color or (0xFF shl 24)
            for (x in 0 until width step 4) {
                val top = h * level + kotlin.math.sin(x / w * (9 + i * 4) + i) * h * 0.05f
                canvas.drawRect(x.toFloat(), top, x + 4f, h, paint)
            }
        }
        return folder.newFile("$name.jpg").apply { outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
    }
}
