package app.sparecam.drive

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

/**
 * Google Drive is connected on a viewer. When the viewer records, it stores a
 * short-lived Drive access token (valid about an hour) at users/<uid>/drive so
 * the camera phone can upload the file. Only this account can read it.
 */
object DriveAccess {
    fun ref(uid: String): DatabaseReference =
        FirebaseDatabase.getInstance().getReference("users").child(uid).child("drive")

    /** Saves a fresh token; Google tokens last 60 minutes, so 55 is kept as the safe limit. */
    suspend fun saveToken(uid: String, token: String) {
        ref(uid).setValue(
            mapOf(
                "accessToken" to token,
                "expiresAt" to System.currentTimeMillis() + 55 * 60 * 1000L,
                "connected" to true,
                "updatedAt" to ServerValue.TIMESTAMP,
            )
        ).await()
    }

    suspend fun disconnect(uid: String) {
        ref(uid).removeValue().await()
    }

    /** A token that is still valid for at least a few minutes, or null. */
    suspend fun usableToken(uid: String): String? {
        val snap = ref(uid).get().await()
        val token = snap.child("accessToken").value as? String ?: return null
        val expires = (snap.child("expiresAt").value as? Number)?.toLong() ?: return null
        return if (expires - System.currentTimeMillis() > 3 * 60 * 1000L) token else null
    }

    fun connected(uid: String): Flow<Boolean> = callbackFlow {
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                trySend(snapshot.child("connected").value == true)
            }
            override fun onCancelled(error: DatabaseError) {
                trySend(false)
            }
        }
        val r = ref(uid)
        r.addValueEventListener(listener)
        awaitClose { r.removeEventListener(listener) }
    }
}
