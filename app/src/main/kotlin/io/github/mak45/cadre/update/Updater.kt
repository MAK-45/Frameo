package io.github.mak45.cadre.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.SystemClock
import android.util.Log
import io.github.mak45.cadre.CadreApp
import io.github.mak45.cadre.MainActivity
import io.github.mak45.cadre.net.isOffline
import io.github.mak45.cadre.net.readJson
import io.github.mak45.cadre.system.DeviceOwner
import io.github.mak45.cadre.system.ReturnButton
import io.github.mak45.cadre.system.ScreenPower
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Cherche les nouvelles versions de l'appli sur GitHub, et les installe : d'elle-même si [DeviceOwner] le permet, sinon quand on
 * touche « Installer ». Reste actif en mode sans échec : une nouvelle version répare un cadre qui plante.
 *
 * Tout se passe sur le thread principal, sauf les échanges avec GitHub.
 */
class Updater(private val app: CadreApp) {
    private class Failure(val trouble: UpdateTrouble) : Exception(trouble.message)

    internal var site = Releases.SITE // remplacée par les tests

    private val installer = app.packageManager.packageInstaller
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    @Volatile // lu aussi par la télécommande
    var state = UpdateState(installedCode())
        private set(value) {
            field = value
            listeners.forEach { it() }
        }

    /**
     * Dernière version confiée à Android sans demander à personne. S'il la refuse, elle attendra qu'on touche « Installer » : la
     * retenter seul la téléchargerait sans fin.
     */
    private val triedFile = File(app.filesDir, "mise-a-jour")

    @Volatile
    private var tried = 0

    private val searchLater = Runnable { search() }
    private val installLater = Runnable { installWhenCalm() }
    private var isFollowing = false
    private var nextSearch = 0L // selon SystemClock.elapsedRealtime()

    /** La session d'installation confiée à Android, dont on attend la réponse. */
    private var session: Int? = null

    /** Android se met au travail. S'il avait posé une question, c'est que quelqu'un vient de dire oui. */
    private val onProgress = object : PackageInstaller.SessionCallback() {
        override fun onProgressChanged(id: Int, progress: Float) {
            if (id == session && progress > HANDED_OVER) state = state.copy(step = UpdateStep.INSTALLING)
        }

        override fun onCreated(id: Int) = Unit
        override fun onBadgingChanged(id: Int) = Unit
        override fun onActiveChanged(id: Int, active: Boolean) = Unit
        override fun onFinished(id: Int, success: Boolean) = Unit
    }

    /** Vrai si Android laisse l'appli installer sans demander. */
    private val isTrusted: Boolean get() = DeviceOwner.isThisApp(app)

    /** Vrai si la version qui attend s'installera sans que personne n'ait rien à faire. */
    val installsAlone: Boolean
        get() = mode == "auto" && state.waiting?.let { it.code != tried } == true && isTrusted

    private val mode: String get() = app.store.current["update"].text("mode")

    fun start() {
        installer.registerSessionCallback(onProgress, app.main)
        // Lancée depuis Android Studio, une version de mise au point ne doit pas se faire remplacer pendant qu'on l'essaie.
        if (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) follow()
    }

    /** Se met à chercher régulièrement, si le réglage le demande. */
    internal fun follow() {
        isFollowing = true
        tried = try {
            triedFile.readText().toInt()
        } catch (_: IOException) {
            0
        } catch (_: NumberFormatException) {
            0
        }
        nextSearch = SystemClock.elapsedRealtime() + FIRST_SEARCH_MS
        app.store.addListener { app.main.post(::plan) }
        plan()
    }

    /** Prévenu sur le thread principal dès que [state] change. */
    fun addListener(listener: () -> Unit) {
        listeners += listener
    }

    fun removeListener(listener: () -> Unit) {
        listeners -= listener
    }

    /** Pour la télécommande. */
    fun describe(): JSONObject = state.describe(installsAlone, isTrusted, app.zone, System.currentTimeMillis())

    fun hint(): String = state.hint(installsAlone, isTrusted)

    /** L'appli va pouvoir installer sans demander : une version attendait peut-être déjà. */
    fun onTrusted() {
        if (isFollowing && mode != "off") search()
    }

    /** Programme la suite, d'après le réglage du moment : la prochaine recherche, et l'installation de la version qui attend. */
    private fun plan() {
        app.main.removeCallbacks(searchLater)
        app.main.removeCallbacks(installLater)
        if (!isFollowing || mode == "off") return
        app.main.postDelayed(searchLater, (nextSearch - SystemClock.elapsedRealtime()).coerceAtLeast(0))
        if (installsAlone && state.trouble == null) app.main.postDelayed(installLater, CALM_CHECK_MS)
    }

    fun search() {
        if (state.isBusy) return
        state = state.copy(step = UpdateStep.SEARCHING, trouble = null)
        app.network.execute {
            try {
                val latest = askLatest()
                app.main.post { onSearched(state.copy(latest = latest, searchedAt = System.currentTimeMillis())) }
            } catch (failure: Failure) {
                app.main.post { onSearched(state.copy(trouble = failure.trouble)) }
            }
        }
    }

    private fun onSearched(result: UpdateState) {
        state = result.copy(step = UpdateStep.IDLE)
        val delay = if (state.trouble == UpdateTrouble.OFFLINE) RETRY_MS else SEARCH_EVERY_MS
        nextSearch = SystemClock.elapsedRealtime() + delay
        plan()
    }

    /** L'appli va s'arrêter, puis redémarrer quelques secondes plus tard : on attend qu'il n'y ait plus personne devant le cadre. */
    private fun installWhenCalm() {
        if (!installsAlone) return
        if (app.remote.display?.canRestart == true) install() else app.main.postDelayed(installLater, CALM_CHECK_MS)
    }

    /** Télécharge la version qui attend, et la confie à Android. */
    fun install() {
        val release = state.waiting ?: return
        if (state.isBusy) return
        session = null // l'essai d'avant est abandonné : ce qu'Android en dira ne compte plus
        state = state.copy(step = UpdateStep.DOWNLOADING, trouble = null)
        app.network.execute {
            try {
                val id = download(release)
                if (isTrusted) remember(release)
                app.main.post { commit(id) }
            } catch (failure: Failure) {
                app.main.post { stopWith(failure.trouble) }
            }
        }
    }

    private fun commit(id: Int) {
        session = id
        state = state.copy(step = UpdateStep.INSTALLING)
        // Android complète cet Intent avec sa réponse : il doit rester modifiable.
        val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val answer = PendingIntent.getBroadcast(
            app, 0, Intent(app, InstallReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or mutable,
        )
        try {
            installer.openSession(id).use { it.commit(answer.intentSender) }
        } catch (error: Exception) { // Android a jeté la session entre-temps : ce n'est pas une raison de planter
            Log.w("Cadre", "Mise à jour perdue : $error")
            stopWith(UpdateTrouble.REFUSED)
        }
    }

    /** Réponse d'Android à [commit]. Après une réussite, c'est la nouvelle version qui la reçoit, et n'a rien à en faire. */
    internal fun onAnswer(intent: Intent) {
        if (intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, 0) != session) return // un ancien essai
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_PENDING_USER_ACTION -> askSomeone(intent)
            else -> {
                Log.w("Cadre", "Mise à jour refusée ($status) : ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                stopWith(
                    when (status) {
                        PackageInstaller.STATUS_FAILURE_ABORTED -> null // quelqu'un a répondu « Annuler »
                        PackageInstaller.STATUS_FAILURE_STORAGE -> UpdateTrouble.STORAGE
                        PackageInstaller.STATUS_FAILURE_CONFLICT -> UpdateTrouble.KEY
                        else -> UpdateTrouble.REFUSED
                    },
                )
            }
        }
    }

    /** Android affiche sa question par-dessus le cadre. Il masque alors le bouton « Retour au cadre », mais pas son retour automatique. */
    private fun askSomeone(answer: Intent) {
        @Suppress("DEPRECATION") // le remplaçant n'existe qu'à partir d'Android 13
        val question = answer.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return stopWith(UpdateTrouble.REFUSED)
        state = state.copy(step = UpdateStep.CONFIRMING)
        app.remote.display?.panels?.close()
        ScreenPower.turnOn(app, QUESTION_MS)
        // Sans CLEAR_TASK, Android ressortirait une ancienne question restée sans réponse, et lui dire oui ne ferait rien.
        ReturnButton.open(app, question.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK), returnAfter = QUESTION_MS)
    }

    /** Le cadre revient au premier plan : la question d'Android n'est plus à l'écran. Si c'est un oui, [onProgress] le dira. */
    fun onReturn() {
        if (state.step == UpdateStep.CONFIRMING) stopWith(null)
    }

    private fun stopWith(trouble: UpdateTrouble?) {
        state = state.copy(step = UpdateStep.IDLE, trouble = trouble)
        plan()
    }

    private fun askLatest(): Release {
        val connection = connect(Releases.latestUrl(site))
        try {
            return when (connection.responseCode) {
                200 -> Releases.parse(connection.readJson(MAX_DESCRIPTION_BYTES))
                404 -> throw Failure(UpdateTrouble.NOTHING)
                else -> throw Failure(UpdateTrouble.SERVICE)
            }
        } catch (_: JSONException) {
            throw Failure(UpdateTrouble.SERVICE)
        } catch (error: IOException) {
            throw failureOf(error)
        } finally {
            connection.disconnect()
        }
    }

    /** Écrit l'APK dans une session d'installation d'Android, sans passer par un fichier. Renvoie le numéro de la session. */
    private fun download(release: Release): Int {
        installer.mySessions.forEach { installer.abandonSession(it.sessionId) } // restes d'un essai interrompu
        val connection = connect(Releases.apkUrl(site, release))
        try {
            if (connection.responseCode != 200) throw Failure(UpdateTrouble.SERVICE)
            val id = createSession(release)
            try {
                installer.openSession(id).use { session ->
                    session.openWrite("cadre.apk", 0, release.size).use { apk ->
                        val size = connection.inputStream.use { it.copyTo(apk) }
                        if (size != release.size) throw IOException("$size octets au lieu de ${release.size}")
                        session.fsync(apk)
                    }
                }
                return id
            } catch (error: IOException) {
                installer.abandonSession(id)
                throw error
            }
        } catch (error: IOException) {
            throw failureOf(error)
        } catch (error: SecurityException) { // un réglage d'Android interdit d'installer des applis
            Log.w("Cadre", "Mise à jour interdite : $error")
            throw Failure(UpdateTrouble.REFUSED)
        } finally {
            connection.disconnect()
        }
    }

    private fun createSession(release: Release): Int {
        val parameters = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        parameters.setAppPackageName(app.packageName)
        parameters.setSize(release.size)
        return try {
            installer.createSession(parameters)
        } catch (_: IOException) {
            throw Failure(UpdateTrouble.STORAGE)
        }
    }

    /** GitHub renvoie vers une autre adresse, que la connexion suit d'elle-même. */
    private fun connect(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = TIMEOUT_MS
        readTimeout = TIMEOUT_MS
    }

    private fun failureOf(error: IOException): Failure {
        Log.w("Cadre", "Mise à jour : $error")
        return Failure(if (error.isOffline) UpdateTrouble.OFFLINE else UpdateTrouble.SERVICE)
    }

    private fun remember(release: Release) {
        tried = release.code
        try {
            triedFile.writeText(release.code.toString())
        } catch (_: IOException) {
            // Mémoire interne pleine : Android refusera sans doute la mise à jour aussi.
        }
    }

    @Suppress("DEPRECATION") // le remplaçant n'existe qu'à partir d'Android 9
    private fun installedCode(): Int = app.packageManager.getPackageInfo(app.packageName, 0).versionCode

    private companion object {
        /** Le temps que le Wi-Fi revienne, après une coupure de courant. */
        const val FIRST_SEARCH_MS = 60_000L
        const val SEARCH_EVERY_MS = 15 * 60_000L
        const val RETRY_MS = 5 * 60_000L
        const val CALM_CHECK_MS = 60_000L

        /** Sans réponse à la question d'Android, le cadre reprend sa place. */
        const val QUESTION_MS = 3 * 60_000L

        /** Avancement d'une session dont Android a tout reçu, mais qu'il n'a pas commencé à installer. */
        const val HANDED_OVER = 0.8f
        const val TIMEOUT_MS = 20_000
        const val MAX_DESCRIPTION_BYTES = 64 * 1024
    }
}

/** Reçoit la réponse d'Android à une demande d'installation. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = (context.applicationContext as CadreApp).updater.onAnswer(intent)
}

/**
 * La nouvelle version vient de remplacer l'ancienne. Entre-temps, Android a pu ressortir l'écran d'accueil d'avant, celui de
 * Frameo par exemple, et il y resterait.
 */
class ReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) MainActivity.open(context)
    }
}
