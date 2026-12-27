package io.github.mak45.cadre.remote

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.WifiManager
import android.os.PowerManager
import android.util.Log
import io.github.mak45.cadre.CadreApp
import io.github.mak45.cadre.engine.Stage
import io.github.mak45.cadre.engine.type
import io.github.mak45.cadre.system.CrashLog
import io.github.mak45.cadre.system.DeviceInfo
import io.github.mak45.cadre.system.ScreenPower
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileNotFoundException
import java.io.IOException
import java.net.Inet4Address
import java.net.NetworkInterface

/** Relie le serveur de la télécommande au reste de l'appli. */
class RemoteService(private val app: CadreApp) : FrameControl {
    /** L'affichage en cours, présent tant que l'activité existe. Fixé et utilisé sur le thread principal. */
    @Volatile
    var display: Stage? = null

    private val api = RemoteApi(app.store, app.schema, this, ::asset)
    private val server = HttpServer { request ->
        api.handle(request).also { response ->
            if (request.method != "GET" && response.status == 200) app.main.post { display?.onCommand() }
        }
    }

    /** Port du serveur, ou 0 s'il est arrêté. */
    internal val port get() = server.port

    /** Gardent le cadre joignable la nuit, écran éteint. Il est branché sur le secteur : pas de batterie à économiser. */
    private val cpu = (app.getSystemService(Context.POWER_SERVICE) as PowerManager)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "cadre:telecommande")

    @Suppress("DEPRECATION") // les modes plus récents ne concernent que l'écran allumé
    private val wifi = (app.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
        .createWifiLock(WifiManager.WIFI_MODE_FULL, "cadre:telecommande")

    fun start() {
        cpu.setReferenceCounted(false)
        wifi.setReferenceCounted(false)
        app.store.addListener { app.network.execute(::sync) }
        app.network.execute(::sync)
    }

    /** Adresse à ouvrir sur le téléphone, ou null sans réseau. */
    fun address(): String? {
        val port = server.port.takeIf { it > 0 } ?: return null
        val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().filter { it.isUp && !it.isLoopback }
        val address = interfaces.sortedByDescending { it.name.startsWith("wlan") }
            .flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
        return address?.let { "http://${it.hostAddress}:$port" }
    }

    @SuppressLint("WakelockTimeout")
    private fun sync() {
        if (app.store.current["remote"].on("enabled")) {
            try {
                server.start(FIRST_PORT)
                cpu.acquire()
                wifi.acquire()
            } catch (error: IOException) {
                Log.w("Cadre", "La télécommande ne peut pas démarrer", error)
            }
        } else {
            server.stop()
            cpu.release()
            wifi.release()
        }
    }

    override fun state(): JSONObject {
        val stage = display
        val photos = app.photos.state
        val problems = JSONObject()
        app.store.current.screens.forEach { screen -> screen.type.missing(app, screen)?.let { problems.put(screen.id, it) } }
        return JSONObject()
            .put("screen", stage?.shownScreen.orEmpty())
            .put("mode", stage?.shownMode?.name ?: "NIGHT_OFF")
            .put("paused", stage?.paused ?: false)
            .put("safeMode", app.safeMode)
            .put(
                "photos",
                JSONObject().put("card", photos.onCard).put("scanning", photos.scanning)
                    .put("count", photos.index.size).put("unreadable", photos.index.unreadable),
            )
            .put("problems", problems)
            .put("update", app.updater.describe())
            .put("solid", JSONObject().put("rate", app.governor.rate).put("percent", Math.round(app.governor.scale * 100)))
            .put("device", DeviceInfo.read(app))
            .put("lastCrash", CrashLog.read(app))
    }

    override fun action(name: String): Boolean {
        val act: (Stage) -> Unit = when (name) {
            "next" -> { stage -> stage.next(1) }
            "previous" -> { stage -> stage.next(-1) }
            "pause" -> { stage -> stage.setPaused(true) }
            "resume" -> { stage -> stage.setPaused(false) }
            "wake" -> { stage ->
                ScreenPower.turnOn(app)
                stage.stayAwake()
            }
            "leaveSafeMode" -> { _ -> app.leaveSafeMode() }
            "searchUpdate" -> { _ -> app.updater.search() }
            "installUpdate" -> { stage ->
                ScreenPower.turnOn(app) // Android demandera peut-être un accord sur l'écran
                stage.stayAwake()
                app.updater.install()
            }
            else -> return false
        }
        app.main.post { display?.let(act) }
        return true
    }

    override fun preview(): ByteArray? = display?.let { ScreenCapture.jpeg(it) }

    override fun folders(): List<String> = app.photos.state.let { it.index.folderNames(it.root) }

    override fun searchPlaces(query: String): JSONArray = app.weather.search(query)

    private fun asset(name: String): ByteArray? = try {
        app.assets.open("remote/$name").use { it.readBytes() }
    } catch (_: FileNotFoundException) {
        null
    }

    private companion object {
        const val FIRST_PORT = 8080
    }
}
