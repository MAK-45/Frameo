package io.github.mak45.cadre

import io.github.mak45.cadre.remote.FrameControl
import io.github.mak45.cadre.update.Release
import io.github.mak45.cadre.update.UpdateState
import io.github.mak45.cadre.update.UpdateStep
import org.json.JSONArray
import org.json.JSONObject
import java.awt.Color
import java.awt.GradientPaint
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.TimeZone
import javax.imageio.ImageIO

/** Faux cadre, pour les tests et pour le serveur de développement de la télécommande. */
class FakeFrame : FrameControl {
    val actions = mutableListOf<String>()

    /** Une nouvelle version se laisse trouver, puis installer en quelques secondes. */
    private var update = UpdateState(INSTALLED)
    private var installedAt = Long.MAX_VALUE

    override fun state(): JSONObject {
        val now = System.currentTimeMillis()
        if (now >= installedAt) update = UpdateState(NEXT.code, latest = NEXT, searchedAt = now)
        return facts().put("update", update.describe(alone = false, trusted = false, zone = TimeZone.getTimeZone("Europe/Paris"), now = now))
    }

    private fun facts() = json(
        """{"screen":"photos-1","mode":"DAY","paused":false,"safeMode":false,
        |"photos":{"card":true,"scanning":false,"count":1284,"unreadable":12},
        |"problems":{"weather-1":"Choisis une ville dans les réglages météo."},
        |"weather":null,"solid":{"rate":58,"percent":100},
        |"device":{"android":"8.1.0","api":27,"model":"RAM","chip":"rk30board","firmware":"RAM_S101_20251229",
        |"screen":"1280×800","webview":"106.0.5249.126","ramMb":982,"freeMb":341,"appMb":38},
        |"lastCrash":""}""".trimMargin(),
    )

    override fun action(name: String): Boolean {
        if (name !in KNOWN) return false
        actions += name
        if (name == "searchUpdate") update = update.copy(latest = NEXT, searchedAt = System.currentTimeMillis())
        if (name == "installUpdate") {
            update = update.copy(step = UpdateStep.INSTALLING)
            installedAt = System.currentTimeMillis() + 4_000
        }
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
        val KNOWN = setOf("next", "previous", "pause", "resume", "wake", "leaveSafeMode", "searchUpdate", "installUpdate")
        const val INSTALLED = 179_837_463 // 27 décembre 2026 à 13:30
        val NEXT = Release(179_844_552, 307_750, listOf("Montre les prochains trains au réveil", "Corrige la météo du soir"))
    }
}
