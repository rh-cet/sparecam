package app.sparecam.ui.camera

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat

/** What the camera phone needs before standby can run reliably. */
data class SetupState(
    val camera: Boolean,
    val microphone: Boolean,
    val notifications: Boolean,
    val battery: Boolean,
) {
    val doneCount: Int get() = listOf(camera, microphone, notifications, battery).count { it }
    val allDone: Boolean get() = doneCount == 4
}

object CameraPermissions {

    fun state(context: Context): SetupState = SetupState(
        camera = granted(context, Manifest.permission.CAMERA),
        microphone = granted(context, Manifest.permission.RECORD_AUDIO),
        notifications = Build.VERSION.SDK_INT < 33 || granted(context, Manifest.permission.POST_NOTIFICATIONS),
        battery = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName),
    )

    private fun granted(context: Context, permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /** Opens Android's "Allow this app to run in the background?" prompt. */
    @SuppressLint("BatteryLife")
    fun batteryIntent(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))

    /** Opens this app's own settings page, for permissions that were denied twice. */
    fun appSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))

    /**
     * Some brands stop background apps even with battery optimisation off.
     * dontkillmyapp.com keeps step-by-step guides for each of them.
     */
    fun brandGuide(): Pair<String, Uri>? {
        val brand = Build.MANUFACTURER.lowercase()
        val known = listOf("samsung", "xiaomi", "oneplus", "oppo", "realme", "vivo", "huawei", "honor", "asus", "motorola", "nokia", "sony", "meizu", "lenovo", "tecno", "infinix")
        val slug = known.firstOrNull { brand.contains(it) } ?: return null
        val name = slug.replaceFirstChar { it.titlecase() }
        return name to Uri.parse("https://dontkillmyapp.com/$slug")
    }
}
