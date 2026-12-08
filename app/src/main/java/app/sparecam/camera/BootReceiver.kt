package app.sparecam.camera

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.sparecam.Notifications
import app.sparecam.data.Prefs
import app.sparecam.data.Role

/**
 * Android 14 and later don't let a camera app start itself after a restart
 * or an app update, so this only reminds the person to tap Start again.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val prefs = Prefs(context)
        if (prefs.role == Role.CAMERA && prefs.standbyWanted) {
            Notifications.restartReminder(context, prefs.cameraName)
        }
    }
}
