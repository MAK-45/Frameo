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
    private var pendingReturn: Runnable? = null

    /**
     * [autoReturn] : l'écran reste allumé, et le cadre revient tout seul après dix minutes sans contact. Livrés à eux-mêmes,
     * les réglages d'Android laisseraient l'écran se couper, et certains cadres ne se rallument plus au doigt.
     */
    fun open(context: Context, intent: Intent, autoReturn: Boolean) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            show(context.applicationContext, autoReturn)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "Cet écran n'existe pas sur ce cadre", Toast.LENGTH_LONG).show()
        }
    }

    fun hide(context: Context) {
        val view = button ?: return
        view.removeCallbacks(pendingReturn)
        windows(context).removeView(view)
        button = null
        pendingReturn = null
    }

    @SuppressLint("ClickableViewAccessibility") // on ne fait que noter le contact, le bouton le traite comme d'habitude
    private fun show(context: Context, autoReturn: Boolean) {
        if (button != null || !Settings.canDrawOverlays(context)) return
        val home = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val view = Ui.button(context, "← Retour au cadre", primary = true) { context.startActivity(home) }
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (autoReturn) {
            // Avec WATCH_OUTSIDE_TOUCH, le bouton est aussi prévenu des contacts qui tombent à côté de lui.
            flags = flags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
            val goHome = Runnable { context.startActivity(home) }
            fun postpone() {
                view.removeCallbacks(goHome)
                view.postDelayed(goHome, AUTO_RETURN_MS)
            }
            view.setOnTouchListener { _, _ -> postpone(); false }
            postpone()
            pendingReturn = goHome
        }
        @Suppress("DEPRECATION")
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val layout = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, type, flags, PixelFormat.TRANSLUCENT,
        )
        layout.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        layout.y = Ui.dp(context, 16)
        windows(context).addView(view, layout)
        button = view
    }

    private fun windows(context: Context) =
        context.applicationContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private const val AUTO_RETURN_MS = 10 * 60_000L
}
