package app.sparecam

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

object Notifications {
    const val CHANNEL_STANDBY = "standby"
    const val CHANNEL_REMINDERS = "reminders"
    const val ID_STANDBY = 1
    const val ID_REMINDER = 2

    private fun openAppIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    fun standby(context: Context, cameraName: String): Notification =
        NotificationCompat.Builder(context, CHANNEL_STANDBY)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("ZpareCam · Standby")
            .setContentText("${cameraName.ifBlank { "This camera" }} is waiting for a viewer")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openAppIntent(context))
            .build()

    fun live(context: Context, cameraName: String): Notification =
        NotificationCompat.Builder(context, CHANNEL_STANDBY)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("ZpareCam · Live")
            .setContentText("${cameraName.ifBlank { "This camera" }} is being watched, with sound")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openAppIntent(context))
            .build()

    /** Shown when standby is off but should be on, such as after a restart. */
    fun restartReminder(context: Context, cameraName: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val n = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("${cameraName.ifBlank { "This camera" }} is off")
            .setContentText("Tap to open ZpareCam and start standby again.")
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context))
            .build()
        NotificationManagerCompat.from(context).notify(ID_REMINDER, n)
    }

    fun clearReminder(context: Context) {
        NotificationManagerCompat.from(context).cancel(ID_REMINDER)
    }
}
