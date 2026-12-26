package io.github.mak45.cadre.remote

import io.github.mak45.cadre.config.ConfigStore
import io.github.mak45.cadre.config.Schema
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

/** Ce que la télécommande peut demander au cadre. Appelé depuis les threads du serveur. */
interface FrameControl {
    /** Ce qui est affiché en ce moment, état de la carte SD, mémoire, version d'Android… */
    fun state(): JSONObject

    /** Exécute une action (`next`, `previous`, `wake`…). Renvoie faux si elle est inconnue. */
    fun action(name: String): Boolean

    /** Capture de l'écran en JPEG, ou null si elle est impossible. */
    fun preview(): ByteArray?

    fun folders(): List<String>

    /** @throws IOException si Internet est injoignable. */
    fun searchPlaces(query: String): JSONArray
}

/**
 * Routes de la télécommande. Les fichiers de la page sont publics ; tout `/api/` exige le code,
 * envoyé dans l'en-tête `X-Pin` (un autre site web ne peut donc pas piloter le cadre à l'insu du téléphone).
 */
class RemoteApi(
    private val store: ConfigStore,
    private val schema: Schema,
    private val control: FrameControl,
    private val asset: (name: String) -> ByteArray?,
    clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val guard = PinGuard(clock)

    fun handle(request: Request): Response = try {
        if (request.path.startsWith("/api/")) api(request) else page(request)
    } catch (_: JSONException) {
        error(400, "Contenu JSON invalide")
    } catch (_: IOException) {
        error(503, "Le cadre n'a pas accès à Internet")
    }

    private fun page(request: Request): Response {
        if (request.method != "GET") return error(405, "Méthode non autorisée")
        val name = if (request.path == "/") "index.html" else request.path.removePrefix("/")
        val type = TYPES[name.substringAfterLast('.', "")]
        val body = if (type != null && '/' !in name) asset(name) else null
        if (type == null || body == null) return error(404, "Page introuvable")
        // Les images des galeries reviennent à chaque affichage de la page : le téléphone les garde un moment.
        return Response(200, type, body, mapOf("Cache-Control" to if (name.endsWith(".jpg")) "max-age=3600" else "no-cache"))
    }

    private fun api(request: Request): Response {
        when (guard.check(store.current["remote"].text("pin"), request.header("X-Pin"))) {
            PinGuard.Verdict.REFUSED -> return error(401, "Code incorrect")
            PinGuard.Verdict.BLOCKED -> return error(429, "Trop d'essais, réessaie dans un moment")
            PinGuard.Verdict.ACCEPTED -> Unit
        }
        return when ("${request.method} ${request.path}") {
            "GET /api/state" -> json(control.state().put("revision", store.current.revision))
            "GET /api/schema" -> json(schema.describe())
            "GET /api/config" -> json(store.current.toJson())
            "PATCH /api/config" -> json(store.update(JSONObject(String(request.body))).toJson())
            "POST /api/action" -> {
                val name = JSONObject(String(request.body)).getString("action")
                if (control.action(name)) json(JSONObject().put("ok", true)) else error(400, "Action inconnue : $name")
            }
            "GET /api/folders" -> json(JSONObject().put("folders", JSONArray(control.folders())))
            "GET /api/places" -> json(JSONObject().put("places", control.searchPlaces(request.query["q"].orEmpty())))
            "GET /api/preview.jpg" ->
                control.preview()?.let { Response(200, "image/jpeg", it, NO_STORE) } ?: error(503, "Aperçu indisponible")
            else -> error(404, "Route inconnue")
        }
    }

    private fun json(body: JSONObject) =
        Response(200, "application/json; charset=utf-8", body.toString().toByteArray(), NO_STORE)

    private fun error(status: Int, message: String) = Response(
        status, "application/json; charset=utf-8", JSONObject().put("error", message).toString().toByteArray(), NO_STORE,
    )

    private companion object {
        val NO_STORE = mapOf("Cache-Control" to "no-store")
        val TYPES = mapOf(
            "html" to "text/html; charset=utf-8", "css" to "text/css; charset=utf-8",
            "js" to "text/javascript; charset=utf-8", "svg" to "image/svg+xml", "png" to "image/png",
            "jpg" to "image/jpeg",
            "webmanifest" to "application/manifest+json",
        )
    }
}
