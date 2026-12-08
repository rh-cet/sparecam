package app.sparecam

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager

class SpareCamApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(Notifications.CHANNEL_STANDBY, "Camera standby", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while this phone is waiting as a camera"
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(Notifications.CHANNEL_REMINDERS, "Reminders", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "For example, a reminder to restart standby after the phone restarts"
            }
        )
    }
}
