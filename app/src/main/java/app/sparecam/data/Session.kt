package app.sparecam.data

import android.content.Context
import app.sparecam.camera.StandbyService

/** Actions that change what this phone is: choosing a role, changing it, logging out. */
object Session {

    suspend fun becomeViewer(context: Context) {
        val prefs = Prefs(context)
        val uid = Account.uid ?: return
        Devices.register(uid, prefs.deviceId, Role.VIEWER, Devices.phoneModel())
        prefs.role = Role.VIEWER
    }

    suspend fun becomeCamera(context: Context, name: String) {
        val prefs = Prefs(context)
        val uid = Account.uid ?: return
        prefs.cameraName = name
        Devices.register(uid, prefs.deviceId, Role.CAMERA, name)
        prefs.role = Role.CAMERA
    }

    /** Stops standby, removes this phone from the account's device list and forgets its role. */
    suspend fun changeRole(context: Context) {
        val prefs = Prefs(context)
        StandbyService.stop(context)
        Account.uid?.let { uid -> runCatching { Devices.remove(uid, prefs.deviceId) } }
        prefs.clearRole()
    }

    suspend fun logOut(context: Context) {
        changeRole(context)
        Account.logOut()
    }
}
