package io.github.mak45.cadre.system

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Point
import android.os.Build
import android.os.Debug
import android.view.WindowManager
import android.webkit.WebView
import org.json.JSONObject

/** Fiche technique du cadre, affichée dans « Infos » sur l'écran et sur le téléphone. */
object DeviceInfo {
    const val FRAMEO_PACKAGE = "net.frameo.frame"

    fun read(context: Context): JSONObject {
        val memory = memory(context)
        val size = screenSize(context)
        return JSONObject()
            .put("android", Build.VERSION.RELEASE)
            .put("api", Build.VERSION.SDK_INT)
            .put("model", "${Build.MANUFACTURER} ${Build.MODEL}")
            .put("chip", "${Build.HARDWARE} · ${Build.SUPPORTED_ABIS.firstOrNull()}")
            .put("firmware", Build.DISPLAY)
            .put("screen", "${size.x} × ${size.y}")
            .put("webview", webViewVersion(context))
            .put("ramMb", memory.totalMem / MB)
            .put("freeMb", memory.availMem / MB)
            .put("appMb", Debug.getPss() / 1024)
            .put("app", version(context, context.packageName))
    }

    fun memory(context: Context) = ActivityManager.MemoryInfo().also {
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it)
    }

    fun isFrameoEnabled(context: Context): Boolean = try {
        context.packageManager.getApplicationInfo(FRAMEO_PACKAGE, 0).enabled
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    @Suppress("DEPRECATION") // le remplaçant n'existe qu'à partir d'Android 11
    private fun screenSize(context: Context) = Point().also {
        (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealSize(it)
    }

    private fun webViewVersion(context: Context): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WebView.getCurrentWebViewPackage()?.let { return it.versionName.orEmpty() }
        }
        return version(context, "com.android.webview").ifEmpty { version(context, "com.google.android.webview") }
    }

    private fun version(context: Context, name: String): String = try {
        context.packageManager.getPackageInfo(name, 0).versionName.orEmpty()
    } catch (_: PackageManager.NameNotFoundException) {
        ""
    }

    private const val MB = 1024 * 1024
}
