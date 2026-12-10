package app.sparecam.camera

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import app.sparecam.data.Prefs
import app.sparecam.drive.DriveAccess
import app.sparecam.drive.DriveAuthException
import app.sparecam.drive.DriveUploader
import app.sparecam.drive.RecordingStatus
import app.sparecam.drive.Recordings
import app.sparecam.live.AudioTap
import app.sparecam.live.Signaling
import app.sparecam.live.WebRtc
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import org.webrtc.VideoTrack
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Records on the camera phone when a viewer presses Record, and uploads the
 * finished file to the Google Drive connected on the viewer. Files wait on the
 * phone until an upload succeeds, and retry whenever a viewer refreshes its
 * Drive access.
 */
class RecordingController(
    private val context: Context,
    private val uid: String,
    private val deviceId: String,
) {
    private val dir = File(context.filesDir, "recordings").apply { mkdirs() }
    private val callRef = Signaling.call(uid, deviceId)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val uploadLock = Mutex()
    private val main = Handler(Looper.getMainLooper())

    private var recorder: Mp4Recorder? = null
    private var track: VideoTrack? = null
    private var key: String? = null
    private var startedAt = 0L
    private val autoStop = Runnable {
        stop()
        callRef.child("record").setValue(false)
    }

    private val tokenListener = object : ValueEventListener {
        override fun onDataChange(snapshot: DataSnapshot) {
            if (snapshot.exists()) uploadPending()
        }
        override fun onCancelled(error: DatabaseError) {}
    }

    val isRecording: Boolean get() = recorder != null

    init {
        DriveAccess.ref(uid).child("accessToken").addValueEventListener(tokenListener)
    }

    fun start(videoTrack: VideoTrack) {
        if (recorder != null) return
        val newKey = Recordings.ref(uid).push().key ?: return
        val r = Mp4Recorder(File(dir, "$newKey.mp4"), WebRtc.eglBase.eglBaseContext)
        recorder = r
        track = videoTrack
        key = newKey
        startedAt = System.currentTimeMillis()
        videoTrack.addSink(r)
        AudioTap.listener = { samples -> r.onAudio(samples) }
        callRef.child("recordingState").setValue(
            mapOf("state" to "recording", "startedAt" to ServerValue.TIMESTAMP)
        )
        main.postDelayed(autoStop, MAX_LENGTH_MS)
    }

    /** Stops the recording (if any), finishes the file and starts the upload. */
    fun stop() {
        val r = recorder ?: return
        val k = key ?: return
        main.removeCallbacks(autoStop)
        runCatching { track?.removeSink(r) }
        AudioTap.listener = null
        recorder = null
        track = null
        key = null
        val began = startedAt
        val duration = System.currentTimeMillis() - began
        callRef.child("recordingState").setValue(mapOf("state" to "idle"))

        val cameraName = Prefs(context).cameraName.ifBlank { "Camera" }
        r.stop { file ->
            main.post {
                if (file == null) return@post
                val title = "$cameraName " + SimpleDateFormat("d MMM yyyy, HH.mm", Locale.getDefault()).format(Date(began)) + ".mp4"
                Recordings.ref(uid).child(k).setValue(
                    mapOf(
                        "cameraId" to deviceId,
                        "cameraName" to cameraName,
                        "title" to title,
                        "startedAt" to began,
                        "durationMs" to duration,
                        "sizeBytes" to file.length(),
                        "status" to RecordingStatus.UPLOADING,
                    )
                ).addOnCompleteListener { uploadPending() }
            }
        }
    }

    /** Uploads every finished file still on this phone, oldest first. */
    fun uploadPending() {
        scope.launch {
            uploadLock.withLock {
                val files = dir.listFiles { f -> f.extension == "mp4" }?.sortedBy { it.lastModified() } ?: return@withLock
                for (file in files) {
                    val k = file.nameWithoutExtension
                    if (k == key) continue // still being recorded
                    val entry = Recordings.ref(uid).child(k)
                    try {
                        val snap = entry.get().await()
                        if (!snap.exists()) continue // details not written yet
                        if (snap.child("status").value == RecordingStatus.SAVED) {
                            file.delete()
                            continue
                        }
                        val token = DriveAccess.usableToken(uid)
                        if (token == null) {
                            entry.child("status").setValue(RecordingStatus.WAITING_FOR_DRIVE)
                            continue
                        }
                        entry.child("status").setValue(RecordingStatus.UPLOADING)
                        val title = snap.child("title").value as? String ?: "${file.nameWithoutExtension}.mp4"
                        val camera = snap.child("cameraName").value as? String ?: "Camera"
                        val uploaded = DriveUploader.upload(token, file, camera, title)
                        entry.updateChildren(
                            mapOf("status" to RecordingStatus.SAVED, "link" to uploaded.link, "driveFileId" to uploaded.id)
                        ).await()
                        file.delete()
                    } catch (e: DriveAuthException) {
                        Log.w(TAG, "Drive access expired", e)
                        entry.child("status").setValue(RecordingStatus.WAITING_FOR_DRIVE)
                    } catch (e: Exception) {
                        Log.w(TAG, "Upload failed; will retry", e)
                        entry.child("status").setValue(RecordingStatus.FAILED)
                    }
                }
            }
        }
    }

    fun release() {
        stop()
        DriveAccess.ref(uid).child("accessToken").removeEventListener(tokenListener)
        // Uploads in progress are allowed to finish; the scope is only cancelled
        // when the service itself is destroyed.
        scope.launch { uploadLock.withLock { } }.invokeOnCompletion { scope.cancel() }
    }

    private companion object {
        const val TAG = "RecordingController"
        const val MAX_LENGTH_MS = 30 * 60 * 1000L
    }
}
