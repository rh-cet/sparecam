package app.sparecam.data

import android.os.Build
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

data class Lenses(val front: Boolean, val back: Boolean, val wide: Boolean)

/** What the camera phone reports about itself while it is online. */
data class CameraHealth(
    /** 0 to 100, or null if not reported yet. */
    val battery: Int?,
    val charging: Boolean,
    /** "wifi", "mobile" or "none". */
    val network: String?,
    /** True while the camera and mic are streaming to a viewer. */
    val cameraInUse: Boolean,
    val micInUse: Boolean,
)

data class CameraDevice(
    val id: String,
    val name: String,
    val model: String,
    val status: String,
    val lastSeen: Long,
    val lenses: Lenses?,
    val health: CameraHealth?,
)

object Status {
    const val STANDBY = "standby"
    const val LIVE = "live"
    const val OFFLINE = "offline"
}

/**
 * Every phone is stored at users/<uid>/devices/<deviceId> with its role,
 * name, model and status. Viewers list the ones whose role is "camera".
 */
object Devices {

    fun ref(uid: String): DatabaseReference =
        FirebaseDatabase.getInstance().getReference("users").child(uid).child("devices")

    /** "Samsung SM-A705MN", "Nothing A063", and so on. */
    fun phoneModel(): String {
        val maker = Build.MANUFACTURER.replaceFirstChar { it.titlecase() }
        val model = Build.MODEL
        return if (model.startsWith(Build.MANUFACTURER, ignoreCase = true)) model else "$maker $model"
    }

    suspend fun register(uid: String, deviceId: String, role: Role, name: String) {
        val data = mapOf(
            "role" to role.name.lowercase(),
            "name" to name,
            "model" to phoneModel(),
            "status" to Status.OFFLINE,
            "lastSeen" to ServerValue.TIMESTAMP,
        )
        ref(uid).child(deviceId).updateChildren(data).await()
    }

    suspend fun rename(uid: String, deviceId: String, name: String) {
        ref(uid).child(deviceId).child("name").setValue(name).await()
    }

    suspend fun remove(uid: String, deviceId: String) {
        ref(uid).child(deviceId).removeValue().await()
    }

    suspend fun saveLenses(uid: String, deviceId: String, lenses: Lenses) {
        ref(uid).child(deviceId).child("lenses").setValue(
            mapOf("front" to lenses.front, "back" to lenses.back, "wide" to lenses.wide)
        ).await()
    }

    /** Live list of this account's cameras, sorted by name. */
    fun cameras(uid: String): Flow<List<CameraDevice>> = callbackFlow {
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val list = snapshot.children
                    .filter { it.child("role").value == "camera" }
                    .map { it.toCamera() }
                    .sortedBy { it.name.lowercase() }
                trySend(list)
            }

            override fun onCancelled(error: DatabaseError) {
                close(error.toException())
            }
        }
        val r = ref(uid)
        r.addValueEventListener(listener)
        awaitClose { r.removeEventListener(listener) }
    }

    private fun DataSnapshot.toCamera(): CameraDevice {
        val lensSnap = child("lenses")
        val lenses = if (lensSnap.exists()) {
            Lenses(
                front = lensSnap.child("front").value as? Boolean ?: false,
                back = lensSnap.child("back").value as? Boolean ?: false,
                wide = lensSnap.child("wide").value as? Boolean ?: false,
            )
        } else null
        return CameraDevice(
            id = key ?: "",
            name = child("name").value as? String ?: "Camera",
            model = child("model").value as? String ?: "",
            status = child("status").value as? String ?: Status.OFFLINE,
            lastSeen = (child("lastSeen").value as? Number)?.toLong() ?: 0L,
            lenses = lenses,
            health = child("health").takeIf { it.exists() }?.let { h ->
                CameraHealth(
                    battery = (h.child("battery").value as? Number)?.toInt(),
                    charging = h.child("charging").value == true,
                    network = h.child("network").value as? String,
                    cameraInUse = h.child("camera").value == true,
                    micInUse = h.child("mic").value == true,
                )
            },
        )
    }
}
