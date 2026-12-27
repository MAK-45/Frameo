package io.github.mak45.cadre.system

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.mak45.cadre.CadreApp

/**
 * L'appli « propriétaire de l'appareil », comme dit Android : le seul moyen, sans root, d'installer ses mises à jour sans
 * demander à chaque fois. `tools/cadre.mjs automatiser` lui donne ce rôle, `restaurer` le lui reprend.
 *
 * Elle ne se sert d'aucun des autres pouvoirs qu'il donne.
 */
object DeviceOwner {
    fun isThisApp(context: Context): Boolean = policy(context)?.isDeviceOwnerApp(context.packageName) == true

    @Suppress("DEPRECATION") // la seule façon de rendre ce rôle sans réinitialiser le cadre
    fun giveUp(context: Context) {
        if (isThisApp(context)) policy(context)?.clearDeviceOwnerApp(context.packageName)
    }

    /** Null sur un Android allégé, sans gestion d'appareil. */
    private fun policy(context: Context) = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
}

/** Android exige qu'une appli en ait un pour lui confier l'appareil. Il la prévient alors. */
class OwnerReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) = (context.applicationContext as CadreApp).updater.onTrusted()
}

/** Rend le rôle quand ADB le demande, et lui seul : Android ne laisse pas ADB le reprendre directement. */
class DisownReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = DeviceOwner.giveUp(context)
}
