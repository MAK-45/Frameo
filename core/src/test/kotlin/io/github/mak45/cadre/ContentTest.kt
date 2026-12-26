package io.github.mak45.cadre

import io.github.mak45.cadre.clock.FrenchTime
import io.github.mak45.cadre.config.Place
import io.github.mak45.cadre.stream.JpegFrame
import io.github.mak45.cadre.stream.LatestFrame
import io.github.mak45.cadre.stream.MjpegReader
import io.github.mak45.cadre.weather.OpenMeteo
import io.github.mak45.cadre.weather.Sky
import org.json.JSONException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

class ContentTest {
    @Test
    fun `l'heure s'ecrit en bon francais`() {
        val expected = mapOf(
            (0 to 0) to "il est minuit", (0 to 30) to "il est minuit et demi", (12 to 32) to "il est midi et demi",
            (1 to 0) to "il est une heure", (13 to 30) to "il est une heure et demie",
            (10 to 15) to "il est dix heures et quart", (11 to 45) to "il est midi moins le quart",
            (12 to 35) to "il est une heure moins vingt-cinq", (23 to 58) to "il est minuit moins cinq",
            (20 to 21) to "il est huit heures vingt", (17 to 4) to "il est cinq heures",
        )
        expected.forEach { (time, sentence) ->
            assertEquals(sentence, FrenchTime.words(time.first, time.second).joinToString(" "))
        }
    }

    @Test
    fun `les previsions Open-Meteo sont lues`() {
        val hours = (0 until 48).map { "2026-12-${25 + it / 24}T%02d:00".format(it % 24) }
        val json = json(
            """{"current":{"time":"2026-12-25T18:45","temperature_2m":-0.6,"apparent_temperature":-4.2,
            |"relative_humidity_2m":87,"is_day":0,"weather_code":73,"wind_speed_10m":12.4},
            |"hourly":{"time":${hours.map { "\"$it\"" }},"temperature_2m":${List(48) { it / 2.0 }},
            |"weather_code":${List(48) { 3 }},"is_day":${List(48) { 1 }},
            |"precipitation_probability":${List(48) { if (it == 19) "null" else "40" }}},
            |"daily":{"time":["2026-12-25","2026-12-26"],"weather_code":[73,0],"temperature_2m_max":[1.6,3.0],
            |"temperature_2m_min":[-3.5,-1.0],"precipitation_probability_max":[90,null]}}""".trimMargin(),
        )
        val weather = OpenMeteo.parseForecast("Lyon", json, fetchedAt = 42)
        assertEquals(-1, weather.temperature)
        assertEquals(Sky.SNOW, weather.sky)
        assertEquals("Neige", weather.description)
        assertEquals("la première heure est l'heure en cours", 18, weather.hours.first().hour)
        assertEquals(24, weather.hours.size)
        assertEquals("une probabilité absente vaut 0", 0, weather.hours[1].rainChance)
        assertEquals(listOf(90, 0), weather.days.map { it.rainChance })
        assertThrows(JSONException::class.java) { OpenMeteo.parseForecast("Lyon", json("""{"error":true}"""), 0) }
    }

    @Test
    fun `les adresses meteo ne dependent pas de la langue du cadre`() {
        val url = OpenMeteo.forecastUrl(Place("Lyon", 45.7485, 4.8467))
        assertTrue(url, "latitude=45.7485&longitude=4.8467" in url)
        assertTrue("name=Saint-%C3%89tienne" in OpenMeteo.searchUrl("Saint-Étienne"))
    }

    @Test
    fun `les villes trouvees indiquent region et pays`() {
        val places = OpenMeteo.parsePlaces(
            json(
                """{"results":[{"name":"Paris","admin1":"Île-de-France","country":"France","latitude":48.85,"longitude":2.35},
                |{"name":"Paris","country":"Canada","latitude":43.2,"longitude":-80.38}]}""".trimMargin(),
            ),
        )
        assertEquals("Île-de-France, France", places.getJSONObject(0).getString("details"))
        assertEquals("Canada", places.getJSONObject(1).getString("details"))
        assertEquals(0, OpenMeteo.parsePlaces(json("{}")).length())
    }

    @Test
    fun `un flux MJPEG est decoupe image par image`() {
        val frames = listOf(jpeg(10), jpeg(200_000), jpeg(30))
        for (withLength in listOf(true, false)) {
            val reader = MjpegReader(stream(frames, withLength).inputStream())
            val frame = JpegFrame()
            frames.forEach {
                reader.next(frame)
                assertArrayEquals("taille annoncée : $withLength", it, frame.bytes.copyOf(frame.length))
            }
            assertThrows(IOException::class.java) { reader.next(frame) }
        }
    }

    @Test
    fun `autre chose qu'un flux MJPEG est refuse sans remplir la memoire`() {
        val page = "<html>".repeat(100_000).toByteArray()
        assertThrows(IOException::class.java) { MjpegReader(page.inputStream()).next(JpegFrame()) }
        val huge = "--x\r\nContent-Length: 2000000000\r\n\r\n".toByteArray()
        assertThrows(IOException::class.java) { MjpegReader(huge.inputStream()).next(JpegFrame()) }
    }

    @Test
    fun `quand le cadre est lent, seule la derniere image compte`() {
        val latest = LatestFrame()
        val reader = MjpegReader(stream(listOf(jpeg(10), jpeg(20), jpeg(30)), withLength = true).inputStream())
        repeat(3) {
            reader.next(latest.writable)
            latest.publish()
        }
        assertEquals("les deux premières sont sautées", 34, latest.take()?.length)
        val waiting = Thread { assertNull(latest.take()) }.apply { start() }
        latest.close()
        waiting.join(2000)
        assertFalse("la fermeture débloque l'attente", waiting.isAlive)
    }

    @Test
    fun `la derniere image peut etre redemandee`() {
        val latest = LatestFrame()
        latest.repeat() // rien à répéter pour l'instant : ne doit pas donner d'image vide
        MjpegReader(stream(listOf(jpeg(10)), withLength = true).inputStream()).next(latest.writable)
        latest.publish()
        val first = latest.take()
        assertEquals(14, first?.length)
        latest.repeat()
        assertSame(first, latest.take())
        latest.repeat()
        MjpegReader(stream(listOf(jpeg(20)), withLength = true).inputStream()).next(latest.writable)
        latest.publish()
        assertEquals("une nouvelle image passe devant", 24, latest.take()?.length)
    }

    @Test
    fun `aucune image n'est melangee entre lecture et affichage`() {
        val latest = LatestFrame()
        val writer = Thread {
            for (value in 1..5000) {
                val size = 500 + value % 300
                MjpegReader(stream(listOf(ByteArray(size) { value.toByte() }), withLength = true).inputStream())
                    .next(latest.writable)
                latest.publish()
            }
            latest.close()
        }.apply { start() }
        var seen = 0
        while (true) {
            val frame = latest.take() ?: break
            assertTrue((1 until frame.length).all { frame.bytes[it] == frame.bytes[0] })
            seen++
        }
        writer.join()
        assertTrue("$seen images", seen > 0)
    }

    /** Fausse image JPEG, avec un marqueur de fin trompeur au milieu. */
    private fun jpeg(size: Int): ByteArray {
        val body = ByteArray(size) { (it % 200).toByte() }
        if (size > 6) {
            body[4] = 0xFF.toByte()
            body[5] = 0xD9.toByte()
        }
        return byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + body + byteArrayOf(0xFF.toByte(), 0xD9.toByte())
    }

    private fun stream(frames: List<ByteArray>, withLength: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        for (frame in frames) {
            out.write("--cadre\r\nContent-Type: image/jpeg\r\n".toByteArray())
            if (withLength) out.write("Content-Length: ${frame.size}\r\n".toByteArray())
            out.write("\r\n".toByteArray())
            out.write(frame)
            out.write("\r\n".toByteArray())
        }
        return out.toByteArray()
    }
}
