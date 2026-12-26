package io.github.mak45.cadre

import io.github.mak45.cadre.remote.FrameControl
import org.json.JSONArray
import org.json.JSONObject
import java.awt.Color
import java.awt.GradientPaint
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.imageio.ImageIO

/** Faux cadre, pour les tests et pour le serveur de développement de la télécommande. */
class FakeFrame : FrameControl {
    val actions = mutableListOf<String>()

    override fun state(): JSONObject = json(
        """{"screen":"photos-1","mode":"DAY","paused":false,"safeMode":false,
        |"photos":{"card":true,"scanning":false,"count":1284,"unreadable":12},
        |"problems":{"weather-1":"Choisis une ville dans les réglages météo."},
        |"weather":null,"solid":{"rate":58,"percent":100},
        |"device":{"android":"8.1.0","api":27,"model":"RAM","chip":"rk30board","firmware":"RAM_S101_20251229",
        |"screen":"1280×800","webview":"106.0.5249.126","ramMb":982,"freeMb":341,"appMb":38,"app":"0.1.0"},
        |"lastCrash":""}""".trimMargin(),
    )

    override fun action(name: String): Boolean {
        if (name !in KNOWN) return false
        actions += name
        return true
    }

    /** Un dégradé, juste pour voir où l'aperçu se place. */
    override fun preview(): ByteArray {
        val image = BufferedImage(480, 300, BufferedImage.TYPE_INT_RGB)
        image.createGraphics().apply {
            paint = GradientPaint(0f, 0f, Color(0x2B4C6F), 480f, 300f, Color(0xE8A15B))
            fillRect(0, 0, 480, 300)
        }
        return ByteArrayOutputStream().also { ImageIO.write(image, "jpg", it) }.toByteArray()
    }

    override fun folders() = listOf("Noël 2025", "Vacances", "Vacances/2024")

    override fun searchPlaces(query: String): JSONArray {
        if (query == "panne") throw IOException("pas de réseau")
        return JSONArray().put(
            JSONObject().put("name", query).put("details", "Auvergne-Rhône-Alpes, France")
                .put("latitude", 45.75).put("longitude", 4.85),
        )
    }

    companion object {
        val KNOWN = setOf("next", "previous", "pause", "resume", "wake", "leaveSafeMode")
    }
}
