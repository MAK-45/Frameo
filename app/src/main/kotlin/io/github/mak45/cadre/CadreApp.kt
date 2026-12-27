package io.github.mak45.cadre

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.os.Process
import io.github.mak45.cadre.config.ConfigStore
import io.github.mak45.cadre.config.GROUPS
import io.github.mak45.cadre.config.Schema
import io.github.mak45.cadre.config.defaultConfig
import io.github.mak45.cadre.engine.SCREEN_TYPES
import io.github.mak45.cadre.photos.PhotoLibrary
import io.github.mak45.cadre.remote.RemoteService
import io.github.mak45.cadre.shape.FrameGovernor
import io.github.mak45.cadre.system.CrashLog
import io.github.mak45.cadre.system.StartGuard
import io.github.mak45.cadre.trains.TrainRepository
import io.github.mak45.cadre.update.Updater
import io.github.mak45.cadre.weather.WeatherRepository
import java.io.File
import java.util.TimeZone
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Objets partagés par toute l'appli. Créés une fois, jamais détruits. */
class CadreApp : Application() {
    val main = Handler(Looper.getMainLooper())

    /** Carte SD et décodage des photos : un seul thread, pour ne jamais décoder deux photos à la fois. */
    val disk: ExecutorService = quietThread("photos")
    val network: ExecutorService = quietThread("reseau")

    val schema = Schema(GROUPS, SCREEN_TYPES)
    lateinit var store: ConfigStore
        private set
    lateinit var photos: PhotoLibrary
        private set
    lateinit var weather: WeatherRepository
        private set
    lateinit var trains: TrainRepository
        private set
    lateinit var remote: RemoteService
        private set
    lateinit var updater: Updater
        private set

    /** Ce qu'un écran veut retrouver quand il revient dans le défilement (position dans les photos…). */
    val memory = HashMap<String, Any>()

    /** Finesse des horloges en relief. Partagée : ce que la puce graphique sait faire ne se mesure qu'une fois. */
    val governor = FrameGovernor()

    /** L'appli a redémarré en boucle : on n'affiche qu'une horloge jusqu'à ce que quelqu'un reprenne la main. */
    var safeMode = false
        private set

    val zone: TimeZone
        get() = store.current["display"].text("timezone").let {
            if (it.isEmpty()) TimeZone.getDefault() else TimeZone.getTimeZone(it)
        }

    override fun onCreate() {
        super.onCreate()
        var guarded = false
        CrashLog.install(this) { guarded && !safeMode }
        val guard = StartGuard(File(filesDir, "demarrages"))
        safeMode = guard.registerStart(System.currentTimeMillis(), packageManager.getPackageInfo(packageName, 0).lastUpdateTime)
        guarded = true
        main.postDelayed(guard::clear, StartGuard.WINDOW_MS)
        if (safeMode) main.postDelayed(::leaveSafeMode, SAFE_MODE_RETRY_MS)

        store = ConfigStore(File(filesDir, "reglages.json"), schema, defaultConfig())
        photos = PhotoLibrary(this).also { it.start() }
        weather = WeatherRepository(this).also { it.start() }
        trains = TrainRepository(this)
        remote = RemoteService(this).also { it.start() }
        updater = Updater(this).also { it.start() }
    }

    fun leaveSafeMode() {
        safeMode = false
        remote.display?.refresh()
    }

    private fun quietThread(name: String): ExecutorService = Executors.newSingleThreadExecutor { task ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            task.run()
        }, name)
    }

    private companion object {
        const val SAFE_MODE_RETRY_MS = 30 * 60_000L
    }
}
