package app.sparecam.drive

import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

object RecordingStatus {
    const val UPLOADING = "uploading"
    const val WAITING_FOR_DRIVE = "waiting"
    const val SAVED = "saved"
    const val FAILED = "failed"
}

data class Recording(
    val id: String,
    val cameraId: String,
    val cameraName: String,
    val title: String,
    val startedAt: Long,
    val durationMs: Long,
    val sizeBytes: Long,
    val status: String,
    val link: String?,
)

/**
 * A list of recordings at users/<uid>/recordings, written by the camera
 * phones. The videos themselves are in Google Drive; this list is what the
 * Recordings tab and the Mac page show.
 */
object Recordings {
    fun ref(uid: String): DatabaseReference =
        FirebaseDatabase.getInstance().getReference("users").child(uid).child("recordings")

    fun all(uid: String): Flow<List<Recording>> = callbackFlow {
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                trySend(snapshot.children.map { it.toRecording() }.sortedByDescending { it.startedAt })
            }
            override fun onCancelled(error: DatabaseError) {
                close(error.toException())
            }
        }
        val r = ref(uid)
        r.addValueEventListener(listener)
        awaitClose { r.removeEventListener(listener) }
    }

    private fun DataSnapshot.toRecording() = Recording(
        id = key ?: "",
        cameraId = child("cameraId").value as? String ?: "",
        cameraName = child("cameraName").value as? String ?: "Camera",
        title = child("title").value as? String ?: "",
        startedAt = (child("startedAt").value as? Number)?.toLong() ?: 0L,
        durationMs = (child("durationMs").value as? Number)?.toLong() ?: 0L,
        sizeBytes = (child("sizeBytes").value as? Number)?.toLong() ?: 0L,
        status = child("status").value as? String ?: RecordingStatus.UPLOADING,
        link = child("link").value as? String,
    )
}
