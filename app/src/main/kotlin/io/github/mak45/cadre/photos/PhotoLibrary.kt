package io.github.mak45.cadre.photos

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import io.github.mak45.cadre.CadreApp
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Trouve les photos de la carte SD et suit son insertion et son retrait.
 * Sans carte, utilise le dossier `Pictures` de la mémoire interne.
 */
class PhotoLibrary(private val app: CadreApp) {
    /** Photographie de l'état : [root] est la racine parcourue, [onCard] dit s'il s'agit de la carte SD. */
    class State(val root: File, val onCard: Boolean, val scanning: Boolean, val index: PhotoIndex)

    @Volatile
    var state = State(internalFolder(), onCard = false, scanning = true, index = PhotoIndex.EMPTY)
        private set

    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun start() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_EJECT)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
            addDataScheme("file")
        }
        app.registerReceiver(
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = rescan()
            },
            filter,
        )
        rescan()
    }

    /** Prévenu sur le thread principal quand la liste des photos change. */
    fun addListener(listener: () -> Unit) {
        listeners += listener
    }

    fun removeListener(listener: () -> Unit) {
        listeners -= listener
    }

    /** Accordé par `tools/cadre.mjs installer`, ou par la question posée au premier démarrage. */
    fun isAllowed(): Boolean =
        app.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    fun rescan() {
        if (!isAllowed()) return
        app.disk.execute {
            val card = cardRoot()
            val root = card ?: internalFolder()
            state = State(root, card != null, scanning = true, index = if (root == state.root) state.index else PhotoIndex.EMPTY)
            state = State(root, card != null, scanning = false, index = PhotoIndex.scan(root, READS_HEIF))
            app.main.post { listeners.forEach { it() } }
        }
    }

    /**
     * Racine de la carte SD, ou null. Android ne donne que le dossier privé de l'appli sur la carte
     * (`/storage/1234-5678/Android/data/…`) ; la racine est juste au-dessus de `Android`.
     */
    private fun cardRoot(): File? = app.getExternalFilesDirs(null).drop(1).filterNotNull()
        .filter { Environment.getExternalStorageState(it) in READABLE }
        .map { File(it.path.substringBefore("/Android/")) }
        .firstOrNull()

    private fun internalFolder(): File =
        @Suppress("DEPRECATION") // accès direct volontaire : l'appli vise Android 9
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)

    private companion object {
        val READABLE = setOf(Environment.MEDIA_MOUNTED, Environment.MEDIA_MOUNTED_READ_ONLY)
        val READS_HEIF = Build.VERSION.SDK_INT >= 28 // Android 9
    }
}
