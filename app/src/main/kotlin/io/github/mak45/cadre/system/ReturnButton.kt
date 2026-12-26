package io.github.mak45.cadre.system

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import io.github.mak45.cadre.MainActivity
import io.github.mak45.cadre.ui.Ui

/**
 * Ouvre les réglages d'Android (ou Frameo) avec un bouton flottant pour revenir.
 *
 * Beaucoup de cadres n'ont ni bouton « Accueil » ni barre de navigation : sans ce bouton, on resterait coincé.
 */
@SuppressLint("StaticFieldLeak") // vue créée avec le contexte de l'application
object ReturnButton {
    private var button: View? = null

    fun open(context: Context, intent: Intent) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            show(context.applicationContext)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "Cet écran n'existe pas sur ce cadre", Toast.LENGTH_LONG).show()
        }
    }

    fun hide(context: Context) {
        button?.let { windows(context).removeView(it) }
        button = null
    }

    private fun show(context: Context) {
        if (button != null || !Settings.canDrawOverlays(context)) return
        val view = Ui.button(context, "← Retour au cadre", primary = true) {
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        @Suppress("DEPRECATION")
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val layout = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT,
        )
        layout.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        layout.y = Ui.dp(context, 16)
        windows(context).addView(view, layout)
        button = view
    }

    private fun windows(context: Context) =
        context.applicationContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
}
