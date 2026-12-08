package app.sparecam.data

import android.content.Context
import java.util.UUID

enum class Role { CAMERA, VIEWER }

/** Small settings kept on this phone only. */
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("sparecam", Context.MODE_PRIVATE)

    /** A random id for this phone, created once and never changed. */
    val deviceId: String
        get() = sp.getString(KEY_DEVICE_ID, null) ?: UUID.randomUUID().toString().also {
            sp.edit().putString(KEY_DEVICE_ID, it).apply()
        }

    var role: Role?
        get() = sp.getString(KEY_ROLE, null)?.let { runCatching { Role.valueOf(it) }.getOrNull() }
        set(value) = sp.edit().putString(KEY_ROLE, value?.name).apply()

    var cameraName: String
        get() = sp.getString(KEY_CAMERA_NAME, null) ?: ""
        set(value) = sp.edit().putString(KEY_CAMERA_NAME, value).apply()

    /** True after the camera's setup checklist has been finished once. */
    var cameraSetupDone: Boolean
        get() = sp.getBoolean(KEY_SETUP_DONE, false)
        set(value) = sp.edit().putBoolean(KEY_SETUP_DONE, value).apply()

    /** True while the person wants standby on; used to remind them after a restart. */
    var standbyWanted: Boolean
        get() = sp.getBoolean(KEY_STANDBY_WANTED, false)
        set(value) = sp.edit().putBoolean(KEY_STANDBY_WANTED, value).apply()

    fun clearRole() {
        sp.edit()
            .remove(KEY_ROLE)
            .remove(KEY_SETUP_DONE)
            .remove(KEY_STANDBY_WANTED)
            .apply()
    }

    private companion object {
        const val KEY_DEVICE_ID = "device_id"
        const val KEY_ROLE = "role"
        const val KEY_CAMERA_NAME = "camera_name"
        const val KEY_SETUP_DONE = "camera_setup_done"
        const val KEY_STANDBY_WANTED = "standby_wanted"
    }
}
