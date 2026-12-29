package io.github.mak45.cadre.trains

import io.github.mak45.cadre.config.Option
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.net.SocketTimeoutException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateExpiredException
import java.security.cert.CertificateNotYetValidException
import java.security.cert.X509Certificate
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Pourquoi les horaires manquent, en une phrase pour celui qui regarde le cadre. */
enum class Trouble(val message: String, /** Vrai si redemander aussitôt n'y changerait rien. */ val isRefusal: Boolean) {
    OFFLINE("Pas d'accès à Internet.", false),
    SECURITY("Le cadre n'arrive pas à ouvrir une liaison sûre avec Île-de-France Mobilités.", false),
    SERVICE("Île-de-France Mobilités ne répond pas.", false),
    KEY("Île-de-France Mobilités refuse ta clé. Vérifie-la dans les réglages de l'écran.", true),
    QUOTA("Ta clé a déjà servi à toutes les demandes permises aujourd'hui.", true),

    /** Leur pare-feu change d'avis d'une minute à l'autre : redemander en vaut la peine. */
    ROBOT("Île-de-France Mobilités prend le cadre pour un robot et refuse de répondre. Ta clé n'y est pour rien.", false),
}

/** Horaires en temps réel d'Île-de-France Mobilités (plateforme PRIM), gratuits avec une clé personnelle. */
object IdfMobilites {
    const val ARGENTEUIL = "47875"
    const val PARIS_SAINT_LAZARE = "58566"

    /**
     * Tous les trains de la ligne J, en une seule réponse. Les autres services donnent les départs d'une gare, mais pas les
     * arrêts qui suivent : impossible d'y voir si un train est direct.
     */
    const val URL = "https://prim.iledefrance-mobilites.fr/marketplace/estimated-timetable?LineRef=STIF:Line::C01739:"

    /** Les gares de la ligne J, par ordre alphabétique. */
    val STATIONS: List<Option> = listOf(
        "47916" to "Andrésy", ARGENTEUIL to "Argenteuil", "43069" to "Asnières-sur-Seine",
        "43070" to "Aubergenville Élisabethville", "51238" to "Bois-Colombes", "46801" to "Boissy-l'Aillerie",
        "46984" to "Bonnières", "47929" to "Chanteloup-les-Vignes", "47930" to "Chars", "411345" to "Chaumont-en-Vexin",
        "43113" to "Colombes", "43114" to "Conflans Fin d'Oise", "47447" to "Conflans-Sainte-Honorine",
        "43116" to "Cormeilles-en-Parisis", "47882" to "Épône - Mézières", "43079" to "Éragny - Neuville",
        "47898" to "Ermont - Eaubonne", "43129" to "Gargenville", "59301" to "Gisors", "47603" to "Herblay",
        "43082" to "Houilles - Carrières-sur-Seine", "46975" to "Issou - Porcheville", "43137" to "Juziers",
        "43143" to "La Frette - Montigny", "411348" to "Lavilletertre", "43236" to "Le Stade",
        "54249" to "Les Clairières de Verneuil", "47881" to "Les Mureaux", "411342" to "Liancourt-Saint-Pierre",
        "43151" to "Limay", "43157" to "Mantes-la-Jolie", "46965" to "Mantes-Station", "43160" to "Maurecourt",
        "46897" to "Meulan - Hardricourt", "44161" to "Montgeroult - Courcelles", "51494" to "Osny",
        PARIS_SAINT_LAZARE to "Paris Saint-Lazare", "47874" to "Poissy", "44411" to "Pontoise", "479059" to "Rosny-sur-Seine",
        "47955" to "Saint-Ouen-l'Aumône Quartier de l'Église", "43189" to "Sannois", "47949" to "Santeuil - Le Perchay",
        "46902" to "Thun le Paradis", "411338" to "Trie-Château", "46926" to "Triel-sur-Seine", "47922" to "Us",
        "43212" to "Val d'Argenteuil", "43217" to "Vaux-sur-Seine", "59038" to "Vernon - Giverny",
        "47964" to "Vernouillet - Verneuil", "47966" to "Villennes-sur-Seine",
    ).map { (id, name) -> Option(id, name) }

    /** Faux si [key] ne peut pas être une clé : vide, ou avec un accent ou une espace pris en la recopiant. */
    fun isKeyReadable(key: String): Boolean = key.isNotEmpty() && key.all { it in '!'..'~' }

    /** Le nom de l'appli. Si elle ne le donne pas, Android en envoie un à sa place, que des milliers d'autres ont en commun. */
    fun agent(version: String, android: String): String = "CadrePhoto/$version (Android $android)".filter { it in ' '..'~' }

    /** Ce que veut dire une réponse autre que 200. L'API répond en JSON : une page ou un texte vient du pare-feu placé devant elle. */
    fun trouble(status: Int, contentType: String?): Trouble = when (status) {
        401, 403 -> if (contentType?.startsWith("text/") == true) Trouble.ROBOT else Trouble.KEY
        429 -> Trouble.QUOTA
        else -> Trouble.SERVICE
    }

    /** Une réponse autre que 200, en une ligne. [ray] : la référence que leur pare-feu donne à la demande, pour qui voudrait leur écrire. */
    fun explain(status: Int, ray: String?): String = "Erreur $status" + if (ray.isNullOrEmpty()) "" else ", référence ${ray.take(MAX_TEXT)}"

    /**
     * Ce qui a fait échouer une demande, en une ligne écrite sous le message : une photo de l'écran suffit alors pour comprendre.
     * Une autorité de certification que le cadre ne connaît pas est nommée : c'est celle qu'il faut lui ajouter.
     */
    fun explain(error: Throwable): String {
        val causes = generateSequence(error) { it.cause }.take(MAX_CAUSES).toList()
        val chain = causes.filterIsInstance<CertPathValidatorException>().firstNotNullOfOrNull { it.certPath }
        val authority = (chain?.certificates?.lastOrNull() as? X509Certificate)?.issuerX500Principal?.name
        val reason = when {
            causes.any { it is CertificateNotYetValidException || it is CertificateExpiredException } ->
                "Certificat hors de ses dates : celle du cadre est peut-être fausse"
            authority != null -> "Autorité inconnue : ${authority.substringAfter("CN=").substringBefore(",")}"
            causes.any { it is SocketTimeoutException } -> "Délai dépassé"
            // Android noie l'essentiel dans une longue phrase : « …SSL routines:OPENSSL_internal:WRONG_VERSION_NUMBER (external… ».
            else -> causes.last().let { "${it.javaClass.simpleName} : ${it.message?.substringAfterLast("OPENSSL_internal:")}" }
        }
        return reason.map { if (it.isISOControl()) ' ' else it }.joinToString("").take(MAX_REASON)
    }

    /**
     * Les trains qui vont de la gare [from] à la gare [to].
     *
     * @throws JSONException si la réponse n'a pas la forme attendue. Un train illisible, lui, est seulement ignoré.
     */
    fun parse(json: JSONObject, from: String, to: String): Timetable {
        val service = json.getJSONObject("Siri").getJSONObject("ServiceDelivery")
        val times = TimeReader()
        val fetchedAt = times.read(service.getString("ResponseTimestamp")) ?: throw JSONException("Heure illisible")
        val trains = ArrayList<Train>()
        for (delivery in objects(service.getJSONArray("EstimatedTimetableDelivery"))) {
            if (delivery.optString("Status") == "false") throw JSONException("Demande refusée")
            for (frame in objects(delivery.optJSONArray("EstimatedJourneyVersionFrame"))) {
                for (journey in objects(frame.optJSONArray("EstimatedVehicleJourney"))) {
                    train(journey, "STIF:StopArea:SP:$from:", "STIF:StopArea:SP:$to:", times)?.let(trains::add)
                }
            }
        }
        return Timetable(fetchedAt, trains)
    }

    /** Null si le train ne fait pas ce trajet, ou s'il ne prend personne au départ. */
    private fun train(journey: JSONObject, from: String, to: String, times: TimeReader): Train? {
        val calls = objects(journey.optJSONObject("EstimatedCalls")?.optJSONArray("EstimatedCall"))
        val start = calls.indexOfFirst { station(it) == from }
        val end = calls.indexOfFirst { station(it) == to }
        if (start < 0 || end <= start) return null
        val departure = calls[start]
        val arrival = calls[end]
        val isCancelled = isCancelled(departure) || isCancelled(arrival)
        if (!isCancelled && departure.optString("DepartureBoardingActivity") == "noBoarding") return null
        val planned = times.read(departure.optString("AimedDepartureTime"))
        val expected = times.read(departure.optString("ExpectedDepartureTime")) ?: planned ?: return null
        return Train(
            mission = text(journey.optJSONArray("JourneyNote")?.optJSONObject(0)),
            platform = text(departure.optJSONObject("DeparturePlatformName")).takeUnless { it == UNDECIDED }.orEmpty(),
            planned = planned ?: expected,
            expected = expected,
            arrival = times.read(arrival.optString("ExpectedArrivalTime")) ?: times.read(arrival.optString("AimedArrivalTime")),
            stops = calls.subList(start + 1, end).filter(::stops).map { text(it.optJSONArray("StopPointName")?.optJSONObject(0)) },
            announcedLate = departure.optString("DepartureStatus") == "DELAYED",
            isCancelled = isCancelled,
            isAtPlatform = departure.optBoolean("VehicleAtStop"),
        )
    }

    private fun station(call: JSONObject) = text(call.optJSONObject("StopPointRef"))

    private fun isCancelled(call: JSONObject) =
        call.optString("ArrivalStatus") == "CANCELLED" || call.optString("DepartureStatus") == "CANCELLED"

    /** Faux si le train traverse la gare sans que personne ne puisse monter ni descendre. */
    private fun stops(call: JSONObject) = !isCancelled(call) &&
        (call.optString("ArrivalBoardingActivity") != "noAlighting" || call.optString("DepartureBoardingActivity") != "noBoarding")

    private fun text(holder: JSONObject?) = holder?.optString("value").orEmpty().trim().take(MAX_TEXT)

    private fun objects(array: JSONArray?): List<JSONObject> =
        if (array == null) emptyList() else (0 until array.length()).mapNotNull(array::optJSONObject)

    private const val MAX_TEXT = 60
    private const val MAX_REASON = 160
    private const val MAX_CAUSES = 8

    /** Écrit à la place de la voie tant qu'elle n'est pas décidée, souvent au départ de Paris Saint-Lazare. */
    private const val UNDECIDED = "unknown"

    /** Lit « 2026-12-26T13:53:20.000Z ». Une par réponse : ce format ne se partage pas entre threads. */
    private class TimeReader {
        private val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT).apply {
            timeZone = TimeZone.getTimeZone("UTC")
            isLenient = false
        }

        fun read(text: String): Long? = if (text.endsWith("Z")) format.parse(text, ParsePosition(0))?.time else null
    }
}

/** Quand redemander les horaires. */
object Pace {
    private const val SECOND = 1000L
    private const val MINUTE = 60 * SECOND
    private const val HOUR = 60 * MINUTE

    /** Ce qu'une clé permet, quand la réponse ne dit pas ce qu'il en reste. */
    private const val DAILY = 1000
    private const val DAY_SECONDS = 24 * 3600

    /**
     * Après une réponse : une fois par minute, ou moins souvent si la clé s'use trop vite. Elle a encore droit à [left] demandes
     * pendant [seconds] secondes ; null quand la réponse ne le dit pas. [stay] : l'écran ne reste affiché que ce temps-là, il
     * suffit que la clé tienne jusque-là.
     */
    fun afterAnswer(left: Int?, seconds: Int?, stay: Long?): Long {
        val period = minOf((seconds ?: DAY_SECONDS) * SECOND, stay ?: Long.MAX_VALUE)
        return (period / (left ?: DAILY).coerceAtLeast(1)).coerceIn(MINUTE, HOUR)
    }

    /** Après [failures] échecs de suite. Une panne passe souvent vite, un refus non. */
    fun afterFailure(trouble: Trouble, failures: Int): Long =
        if (trouble.isRefusal) 10 * MINUTE else minOf(10 * SECOND shl (failures - 1).coerceIn(0, 5), 5 * MINUTE)
}
