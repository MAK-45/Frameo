package io.github.mak45.cadre.net

import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection

/** Lit une réponse JSON d'au plus [limit] octets. Toute erreur, y compris de format, devient une [IOException]. */
fun HttpURLConnection.readJson(limit: Int): JSONObject {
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
    return try {
        JSONObject(body.toString("UTF-8"))
    } catch (error: JSONException) {
        throw IOException(error)
    }
}
