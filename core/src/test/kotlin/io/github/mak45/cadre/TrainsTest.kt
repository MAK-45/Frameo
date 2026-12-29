package io.github.mak45.cadre

import io.github.mak45.cadre.trains.IdfMobilites
import io.github.mak45.cadre.trains.Pace
import io.github.mak45.cadre.trains.Timetable
import io.github.mak45.cadre.trains.Train
import io.github.mak45.cadre.trains.Trouble
import io.github.mak45.cadre.trains.parisTime
import io.github.mak45.cadre.trains.splitName
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.security.cert.CertPath
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.CertificateNotYetValidException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLProtocolException

/** Les réponses d'exemple reprennent la forme de vraies réponses d'Île-de-France Mobilités, réduites à l'essentiel. */
class TrainsTest {
    private val argenteuil = IdfMobilites.ARGENTEUIL
    private val paris = IdfMobilites.PARIS_SAINT_LAZARE

    @Test
    fun `seuls les trains qui vont du depart a l'arrivee sont gardes, dans l'ordre`() {
        val timetable = parse(
            journey("PUCA", call(argenteuil, "13:53:20"), call(paris, "14:03:00")),
            journey("PAPE", call(argenteuil, "13:51:30"), call(COLOMBES, "13:55:00"), call(paris, "14:08:00")),
            journey("APOR", call(paris, "13:45:00"), call(argenteuil, "13:55:00")), // dans l'autre sens
            journey("MALA", call(HOUILLES, "13:46:00"), call(paris, "13:58:00")), // ne passe pas par Argenteuil
            journey("ACOR", call(argenteuil, "13:47:00"), call(HERBLAY, "14:00:00")), // s'éloigne de Paris
        )
        assertEquals(listOf("PAPE", "PUCA"), timetable.upcoming(NOW).map { it.mission })
        val train = timetable.upcoming(NOW).last()
        assertEquals("14:53", parisTime(train.expected))
        assertEquals("15:03", parisTime(train.arrival!!))
        assertEquals("22", train.platform)
        assertEquals("la durée correspond aux deux heures affichées", 10, train.duration)
    }

    @Test
    fun `un train est direct s'il ne s'arrete nulle part en route`() {
        val (omnibus, direct) = parse(
            journey(
                "PAPE", call("47603", "13:41:00"), call(argenteuil, "13:51:30"), call(LE_STADE, "13:54:00"),
                call(COLOMBES, "13:56:00"), call(paris, "14:08:00"),
            ),
            journey("PUCA", call("47603", "13:43:00"), call(argenteuil, "13:53:20"), call(paris, "14:03:00")),
        ).upcoming(NOW)
        assertFalse(omnibus.isDirect)
        assertEquals("les gares d'avant Argenteuil ne comptent pas", listOf("Le Stade", "Colombes"), omnibus.stops)
        assertTrue(direct.isDirect)
    }

    @Test
    fun `une gare supprimee ou traversee sans s'arreter ne compte pas comme un arret`() {
        val train = parse(
            journey(
                "PAPE", call(argenteuil, "13:51:30"), call(LE_STADE, "13:54:00", status = "CANCELLED"),
                call(COLOMBES, "13:56:00", board = false, alight = false), call(paris, "14:08:00"),
            ),
        ).upcoming(NOW).single()
        assertTrue(train.isDirect)
        assertFalse(train.isCancelled)
    }

    @Test
    fun `un train supprime reste annonce, meme s'il ne l'est que d'un cote du trajet`() {
        val trains = parse(
            journey("PAPE", call(argenteuil, "13:51:30", status = "CANCELLED"), call(paris, "14:08:00", status = "CANCELLED")),
            journey("PUCA", call(argenteuil, "13:53:20"), call(paris, "14:03:00", status = "CANCELLED")),
            journey("POCA", call(argenteuil, "13:57:50"), call(paris, "14:08:00")),
        )
        assertEquals(listOf(true, true, false), trains.upcoming(NOW).map { it.isCancelled })
        assertEquals("le prochain est le premier qui roule vraiment", "POCA", trains.next(NOW)?.mission)
    }

    @Test
    fun `un train qui ne prend personne a la gare de depart n'est pas propose`() {
        assertNull(parse(journey("PAPE", call(argenteuil, "13:51:30", board = false), call(paris, "14:08:00"))).next(NOW))
    }

    @Test
    fun `le retard se lit dans les heures, et pas seulement dans le statut`() {
        val (late, vague, seconds) = parse(
            // Vu en vrai : plus de cinq minutes d'écart, et pourtant « à l'heure ».
            journey("PAPE", call(argenteuil, "13:51:30", expected = "13:57:10"), call(paris, "14:08:00", expected = "14:13:20")),
            // Vu en vrai aussi : « retardé », sans nouvelle heure.
            journey("PUCA", call(argenteuil, "13:58:20", status = "DELAYED"), call(paris, "14:08:00")),
            journey("POCA", call(argenteuil, "14:00:20", expected = "14:00:46"), call(paris, "14:10:00")),
        ).upcoming(NOW)
        assertEquals(5, late.delay)
        assertTrue(late.isLate)
        assertEquals("14:51", parisTime(late.planned))
        assertEquals("14:57", parisTime(late.expected))
        assertEquals("15:13", parisTime(late.arrival!!))
        assertTrue(vague.isLate)
        assertEquals(0, vague.delay)
        assertFalse("quelques secondes ne sont pas un retard", seconds.isLate)
    }

    @Test
    fun `sans heure attendue, celle de l'horaire sert`() {
        val train = parse(
            journey("PUCA", call(argenteuil, "13:53:20", expected = null), call(paris, "14:03:00", expected = null)),
        ).next(NOW)!!
        assertEquals("14:53", parisTime(train.expected))
        assertEquals("15:03", parisTime(train.arrival!!))
    }

    @Test
    fun `les minutes sont arrondies vers le bas, pour ne jamais faire rater un train`() {
        val train = train(departs = NOW + 5 * MINUTE)
        assertEquals(5, train.minutesLeft(NOW))
        assertEquals(4, train.minutesLeft(NOW + 1))
        assertEquals(4, train.minutesLeft(NOW + MINUTE))
        assertEquals(0, train.minutesLeft(NOW + 4 * MINUTE + 1))
        assertEquals("jamais négatif", 0, train.minutesLeft(NOW + 9 * MINUTE))
    }

    @Test
    fun `un train disparait des qu'il est parti`() {
        val timetable = Timetable(NOW, listOf(train(NOW + 5 * MINUTE), train(NOW + 2 * MINUTE)))
        assertEquals(listOf(2, 5), timetable.upcoming(NOW).map { it.minutesLeft(NOW) })
        assertEquals(2, timetable.upcoming(NOW + 2 * MINUTE).size)
        assertEquals(1, timetable.upcoming(NOW + 2 * MINUTE + 1).size)
        assertNull(timetable.next(NOW + 6 * MINUTE))
    }

    @Test
    fun `la liste s'arrete avant l'heure ou elle aurait des trous`() {
        val timetable = Timetable(
            NOW,
            listOf(
                train(NOW + 59 * MINUTE), train(NOW + 61 * MINUTE),
                train(planned = NOW + 50 * MINUTE, departs = NOW + 75 * MINUTE), // en retard : il est bien annoncé
            ),
        )
        assertEquals(listOf(59, 75), timetable.upcoming(NOW).map { it.minutesLeft(NOW) })
    }

    @Test
    fun `l'affichage est refait pile quand il change`() {
        // Minuterie : la prochaine minute de l'horloge, à 14:45:00, soit dans 30 s.
        val now = NOW + 30_000
        assertEquals(NOW + MINUTE, Timetable(now, emptyList()).nextChange(now))
        // Un train part dans 2 min 10 s : dans 10 s, il ne restera plus que « 1 min ».
        val timetable = Timetable(now, listOf(train(now + 130_000), train(now + 400_000)))
        assertEquals(now + 10_001, timetable.nextChange(now))
        assertEquals(2, timetable.next(now + 10_000)?.minutesLeft(now + 10_000))
        assertEquals(1, timetable.next(now + 10_001)?.minutesLeft(now + 10_001))
        // Et l'affichage change encore à l'instant où il part.
        val leaving = Timetable(now, listOf(train(now + 4_000)))
        assertEquals(now + 4_001, leaving.nextChange(now))
        assertNull(leaving.next(leaving.nextChange(now)))
    }

    @Test
    fun `les heures sont celles de Paris, ete comme hiver`() {
        assertEquals("14:53", parisTime(instant("2026-12-26T13:53:20.000Z")))
        assertEquals("15:53", parisTime(instant("2026-07-14T13:53:20.000Z")))
        assertEquals("00:05", parisTime(instant("2026-12-26T23:05:00.000Z")))
    }

    @Test
    fun `une reponse abimee est refusee ou lue sans ses parties illisibles`() {
        assertThrows(JSONException::class.java) { IdfMobilites.parse(json("{}"), argenteuil, paris) }
        assertThrows(JSONException::class.java) { IdfMobilites.parse(answer(at = "hier"), argenteuil, paris) }
        assertThrows("une erreur annoncée avec un code 200", JSONException::class.java) {
            IdfMobilites.parse(answer(status = "false"), argenteuil, paris)
        }
        assertNull("la nuit, aucun train n'est annoncé", IdfMobilites.parse(answer(), argenteuil, paris).next(NOW))
        val timetable = parse(
            JSONObject(),
            json("""{"EstimatedCalls":{"EstimatedCall":[null,42,{"StopPointRef":{}}]}}"""),
            journey("RIEN", call(argenteuil, null), call(paris, "14:03:00")),
            journey("FLOU", call(argenteuil, "13:5x:20"), call(paris, "14:03:00")),
            journey("PUCA", call(argenteuil, "13:53:20"), call(paris, null)),
        )
        val train = timetable.upcoming(NOW).single()
        assertEquals("PUCA", train.mission)
        assertNull("l'arrivée n'est pas annoncée", train.arrival)
        assertNull(train.duration)
    }

    @Test
    fun `la voie reste vide tant qu'elle n'est pas decidee`() {
        fun platform(name: String?): String {
            val departure = call(argenteuil, "13:51:30").put("DeparturePlatformName", name?.let { JSONObject().put("value", it) })
            return parse(journey("PUCA", departure, call(paris, "14:03:00"))).next(NOW)!!.platform
        }
        assertEquals("22", platform("22"))
        assertEquals("écrit par le service au départ de Saint-Lazare", "", platform("unknown"))
        assertEquals("", platform(null))
    }

    @Test
    fun `un train a quai est signale`() {
        val call = call(argenteuil, "13:45:20").put("VehicleAtStop", true)
        assertTrue(parse(journey("PUCA", call, call(paris, "14:03:00"))).next(NOW)!!.isAtPlatform)
        assertFalse(parse(journey("PUCA", call(argenteuil, "13:45:20"), call(paris, "14:03:00"))).next(NOW)!!.isAtPlatform)
    }

    @Test
    fun `les demandes s'etalent pour que la cle dure toute la journee`() {
        assertEquals("rien ne presse la clé : une par minute", MINUTE, Pace.afterAnswer(left = 900, seconds = 10 * 3600, stay = null))
        val allDay = Pace.afterAnswer(left = 1000, seconds = 24 * 3600, stay = null)
        assertTrue("$allDay", allDay * 1000 >= 24 * 3_600_000L)
        assertEquals("il en reste peu", 6 * MINUTE, Pace.afterAnswer(left = 10, seconds = 3600, stay = null))
        assertEquals("plus aucune : on attend la remise à zéro", 30 * MINUTE, Pace.afterAnswer(left = 0, seconds = 1800, stay = null))
        assertTrue("sans indication, de quoi tenir avec 1 000 demandes", Pace.afterAnswer(null, null, stay = null) * 1000 >= 24 * 3_600_000L)
        assertTrue("mais jamais des heures sans rien", Pace.afterAnswer(left = 1, seconds = 80_000, stay = null) <= 60 * MINUTE)
    }

    @Test
    fun `un ecran qui ne reste que vingt minutes demande les horaires chaque minute`() {
        assertEquals("même à minuit, quand la clé doit tenir 24 h", MINUTE, Pace.afterAnswer(left = 999, seconds = 86_000, stay = 20 * MINUTE))
        assertEquals("sans indication", MINUTE, Pace.afterAnswer(null, null, stay = 20 * MINUTE))
        assertEquals("il en reste dix : de quoi tenir jusqu'au départ", 2 * MINUTE, Pace.afterAnswer(left = 10, seconds = 80_000, stay = 20 * MINUTE))
    }

    @Test
    fun `apres une panne le cadre insiste de moins en moins, et pas du tout apres un refus`() {
        val waits = (1..8).map { Pace.afterFailure(Trouble.OFFLINE, failures = it) }
        assertTrue("au démarrage, le Wi-Fi arrive en quelques secondes : ${waits.first()}", waits.first() <= 10_000)
        assertEquals(waits.sorted(), waits)
        assertEquals(5 * MINUTE, waits.last())
        for (refusal in listOf(Trouble.KEY, Trouble.QUOTA)) {
            assertTrue("$refusal", Pace.afterFailure(refusal, failures = 1) >= 10 * MINUTE)
        }
        assertEquals("le pare-feu, lui, change parfois d'avis", waits, (1..8).map { Pace.afterFailure(Trouble.ROBOT, failures = it) })
    }

    @Test
    fun `une cle refusee ne se confond pas avec un cadre pris pour un robot`() {
        assertEquals(Trouble.KEY, IdfMobilites.trouble(401, "application/json"))
        assertEquals(Trouble.KEY, IdfMobilites.trouble(403, null))
        assertEquals("page de vérification du pare-feu", Trouble.ROBOT, IdfMobilites.trouble(403, "text/html; charset=UTF-8"))
        assertEquals("« error code: 1010 »", Trouble.ROBOT, IdfMobilites.trouble(403, "text/plain; charset=UTF-8"))
        assertEquals(Trouble.QUOTA, IdfMobilites.trouble(429, "application/json"))
        assertEquals(Trouble.SERVICE, IdfMobilites.trouble(502, "text/html"))
    }

    @Test
    fun `ce qui a empeche la demande tient en une ligne`() {
        val unknown = CertPathValidatorException("Trust anchor for certification path not found.", null, chain(ISRG_ROOT_X2), -1)
        val handshake = SSLHandshakeException("java.security.cert.CertPathValidatorException…").apply { initCause(CertificateException(unknown)) }
        assertEquals("celle qui manque au cadre est nommée", "Autorité inconnue : ISRG Root X2", IdfMobilites.explain(handshake))

        val early = CertificateException("Chain validation failed", CertPathValidatorException("timestamp check failed", CertificateNotYetValidException()))
        assertTrue("date" in IdfMobilites.explain(SSLHandshakeException("").apply { initCause(early) }))
        assertEquals("Délai dépassé", IdfMobilites.explain(SocketTimeoutException("failed to connect after 15000ms")))
        assertEquals("SocketException : Connection reset", IdfMobilites.explain(SocketException("Connection reset")))
        assertEquals("IOException : null", IdfMobilites.explain(IOException()))
        assertEquals("Erreur 503", IdfMobilites.explain(503, null))
        assertEquals("de quoi leur écrire", "Erreur 403, référence 9f1c2b7e-CDG", IdfMobilites.explain(403, "9f1c2b7e-CDG"))
    }

    @Test
    fun `le cadre dit son nom, sans rien qui empecherait la demande de partir`() {
        assertEquals("CadrePhoto/2026.12.28.2100 (Android 8.1.0)", IdfMobilites.agent("2026.12.28.2100", "8.1.0"))
        assertEquals("un fabricant écrit ce qu'il veut", "CadrePhoto/1 (Android 8.1)", IdfMobilites.agent("1", "8.1\n安卓"))
    }

    @Test
    fun `une longue erreur d'Android est reduite a l'essentiel`() {
        val native = "SSL handshake aborted: ssl=0x7c1f: Failure in SSL library, usually a protocol error\n" +
            "error:1000042e:SSL routines:OPENSSL_internal:TLSV1_ALERT_PROTOCOL_VERSION (external/boringssl/src/ssl/tls_record.cc:592)"
        val reason = IdfMobilites.explain(SSLHandshakeException("Handshake failed").apply { initCause(SSLProtocolException(native)) })
        assertTrue(reason, reason.startsWith("SSLProtocolException : TLSV1_ALERT_PROTOCOL_VERSION"))
        val page = IdfMobilites.explain(JSONException("Value <html>\n<body>${"x".repeat(5000)}"))
        assertTrue("une ligne, et pas toute la page", '\n' !in page && page.length < 200)
        val loop = IOException("a").apply { initCause(IOException("b", this)) }
        assertTrue("deux erreurs qui se renvoient l'une à l'autre", IdfMobilites.explain(loop).startsWith("IOException"))
    }

    @Test
    fun `une cle recopiee de travers est reperee avant d'etre envoyee`() {
        assertTrue(IdfMobilites.isKeyReadable("aB3".repeat(10)))
        for (wrong in listOf("", "clé", "abc def", "abc\u00A0")) assertFalse("« $wrong »", IdfMobilites.isKeyReadable(wrong))
    }

    @Test
    fun `chaque gare de la ligne a son numero et son nom`() {
        val stations = IdfMobilites.STATIONS
        assertEquals(stations.size, stations.map { it.value }.toSet().size)
        assertEquals(stations.size, stations.map { it.label }.toSet().size)
        assertEquals("Argenteuil", stations.first { it.value == argenteuil }.label)
        assertEquals("Paris Saint-Lazare", stations.first { it.value == paris }.label)
        val plain = stations.map { it.label.replace("É", "E").lowercase() }
        assertEquals("par ordre alphabétique", plain.sorted(), plain)
    }

    @Test
    fun `un nom de gare trop long se coupe en deux lignes equilibrees`() {
        assertEquals(listOf("Asnières-", "sur-Seine"), splitName("Asnières-sur-Seine"))
        assertEquals(listOf("Bois-", "Colombes"), splitName("Bois-Colombes"))
        assertEquals(listOf("Le", "Stade"), splitName("Le Stade"))
        assertEquals(listOf("Houilles -", "Carrières-sur-Seine"), splitName("Houilles - Carrières-sur-Seine"))
        assertEquals(listOf("Colombes"), splitName("Colombes"))
    }

    private fun chain(certificate: String): CertPath = CertificateFactory.getInstance("X.509").let {
        it.generateCertPath(listOf(it.generateCertificate(certificate.byteInputStream())))
    }

    private fun train(departs: Long, planned: Long = departs) = Train(
        mission = "PUCA", platform = "22", planned = planned, expected = departs, arrival = departs + 10 * MINUTE, stops = emptyList(),
    )

    private fun parse(vararg journeys: JSONObject) = IdfMobilites.parse(answer(*journeys), argenteuil, paris)

    private fun answer(vararg journeys: JSONObject, at: String = "2026-12-26T13:44:00.000Z", status: String = "true") =
        JSONObject().put(
            "Siri",
            JSONObject().put(
                "ServiceDelivery",
                JSONObject().put("ResponseTimestamp", at).put(
                    "EstimatedTimetableDelivery",
                    JSONArray().put(
                        JSONObject().put("Status", status).put(
                            "EstimatedJourneyVersionFrame",
                            JSONArray().put(JSONObject().put("EstimatedVehicleJourney", JSONArray(journeys.toList()))),
                        ),
                    ),
                ),
            ),
        )

    private fun journey(mission: String, vararg calls: JSONObject) = JSONObject()
        .put("JourneyNote", JSONArray().put(JSONObject().put("value", mission)))
        .put("EstimatedCalls", JSONObject().put("EstimatedCall", JSONArray(calls.toList())))

    /** Un passage en gare. Les heures sont en temps universel, une heure de moins qu'à Paris en hiver. */
    private fun call(
        station: String, planned: String?, expected: String? = planned, status: String = "ON_TIME",
        board: Boolean = status != "CANCELLED", alight: Boolean = status != "CANCELLED",
    ): JSONObject {
        val call = JSONObject()
            .put("StopPointRef", JSONObject().put("value", "STIF:StopArea:SP:$station:"))
            .put("StopPointName", JSONArray().put(JSONObject().put("value", NAMES[station] ?: station)))
            .put("ArrivalStatus", status).put("DepartureStatus", status)
            .put("ArrivalBoardingActivity", if (alight) "alighting" else "noAlighting")
            .put("DepartureBoardingActivity", if (board) "boarding" else "noBoarding")
            .put("DeparturePlatformName", JSONObject().put("value", "22"))
        for (kind in listOf("Arrival", "Departure")) {
            planned?.let { call.put("Aimed${kind}Time", "2026-12-26T$it.000Z") }
            expected?.let { call.put("Expected${kind}Time", "2026-12-26T$it.000Z") }
        }
        return call
    }

    private companion object {
        const val MINUTE = 60_000L
        const val COLOMBES = "43113"
        const val LE_STADE = "43236"
        const val HOUILLES = "43082"
        const val HERBLAY = "47603"
        val NAMES = IdfMobilites.STATIONS.associate { it.value to it.label }

        /** Une autorité réelle, qui se signe elle-même. */
        const val ISRG_ROOT_X2 = """-----BEGIN CERTIFICATE-----
MIICGzCCAaGgAwIBAgIQQdKd0XLq7qeAwSxs6S+HUjAKBggqhkjOPQQDAzBPMQsw
CQYDVQQGEwJVUzEpMCcGA1UEChMgSW50ZXJuZXQgU2VjdXJpdHkgUmVzZWFyY2gg
R3JvdXAxFTATBgNVBAMTDElTUkcgUm9vdCBYMjAeFw0yMDA5MDQwMDAwMDBaFw00
MDA5MTcxNjAwMDBaME8xCzAJBgNVBAYTAlVTMSkwJwYDVQQKEyBJbnRlcm5ldCBT
ZWN1cml0eSBSZXNlYXJjaCBHcm91cDEVMBMGA1UEAxMMSVNSRyBSb290IFgyMHYw
EAYHKoZIzj0CAQYFK4EEACIDYgAEzZvVn4CDCuwJSvMWSj5cz3es3mcFDR0HttwW
+1qLFNvicWDEukWVEYmO6gbf9yoWHKS5xcUy4APgHoIYOIvXRdgKam7mAHf7AlF9
ItgKbppbd9/w+kHsOdx1ymgHDB/qo0IwQDAOBgNVHQ8BAf8EBAMCAQYwDwYDVR0T
AQH/BAUwAwEB/zAdBgNVHQ4EFgQUfEKWrt5LSDv6kviejM9ti6lyN5UwCgYIKoZI
zj0EAwMDaAAwZQIwe3lORlCEwkSHRhtFcP9Ymd70/aTSVaYgLXTWNLxBo1BfASdW
tL4ndQavEi51mI38AjEAi/V3bNTIZargCyzuFJ0nN6T5U6VR5CmD1/iQMVtCnwr1
/q4AaOeMSQ+2b1tbFfLn
-----END CERTIFICATE-----"""

        /** 14:44:00 à Paris. */
        val NOW = instant("2026-12-26T13:44:00.000Z")

        fun instant(text: String): Long = java.time.Instant.parse(text).toEpochMilli()
    }
}
