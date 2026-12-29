package io.github.mak45.cadre.net

import android.os.SystemClock
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException

/** Une réponse, bonne ou mauvaise. */
class Reply(
    val status: Int, private val headers: Map<String, String>, /** Vide si la réponse est mauvaise. */ val body: String,
    /** Quand elle a commencé à arriver, selon [SystemClock.elapsedRealtime]. La lire peut prendre plusieurs secondes. */
    val receivedAt: Long,
) {
    fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
}

/** Vrai si c'est Internet qui manque, et non le site qui répond mal. */
val IOException.isOffline: Boolean get() = this is UnknownHostException || this is ConnectException

/** Vrai si le site n'a pas prouvé qui il est. Faux si les deux n'ont pas réussi à s'entendre sur une façon de chiffrer. */
val SSLException.isAboutIdentity: Boolean
    get() = this is SSLPeerUnverifiedException || generateSequence<Throwable>(this) { it.cause }.any { it is CertificateException }

/** Demande [url] par Android, et lit une réponse d'au plus [limit] octets. */
fun httpGet(url: String, headers: Map<String, String>, limit: Int): Reply {
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.connectTimeout = TIMEOUT_MS
    connection.readTimeout = TIMEOUT_MS
    for ((name, value) in headers) connection.setRequestProperty(name, value)
    try {
        val status = connection.responseCode
        val receivedAt = SystemClock.elapsedRealtime()
        val received = connection.headerFields.filterKeys { it != null }.mapValues { it.value.last() } // null : la ligne « HTTP/1.1 200 OK »
        return Reply(status, received, if (status == 200) connection.readText(limit) else "", receivedAt)
    } finally {
        connection.disconnect()
    }
}

/** Lit une réponse JSON d'au plus [limit] octets. Toute erreur, y compris de format, devient une [IOException]. */
fun HttpURLConnection.readJson(limit: Int): JSONObject = try {
    JSONObject(readText(limit))
} catch (error: JSONException) {
    throw IOException(error)
}

private fun HttpURLConnection.readText(limit: Int): String {
    val body = ByteArrayOutputStream()
    val chunk = ByteArray(8 * 1024)
    inputStream.use {
        while (true) {
            val n = it.read(chunk)
            if (n < 0) break
            body.write(chunk, 0, n)
            if (body.size() > limit) throw IOException("Réponse trop longue")
        }
    }
    return body.toString("UTF-8")
}

private const val TIMEOUT_MS = 15_000
