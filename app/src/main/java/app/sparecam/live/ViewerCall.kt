package app.sparecam.live

import android.content.Context
import android.util.Log
import app.sparecam.live.Signaling.toMap
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.VideoTrack
import java.util.UUID

enum class CallState { WAKING, CONNECTING, LIVE, RECONNECTING, NO_ANSWER, TAKEN_OVER, FAILED, ENDED }

/**
 * The viewer's side of one live view: sends an offer through Firebase,
 * receives the camera's video and audio, and cleans up on [close].
 */
class ViewerCall(
    private val context: Context,
    uid: String,
    cameraId: String,
    private val initialLens: String,
) {
    private val callRef = Signaling.call(uid, cameraId)
    private val sessionId = UUID.randomUUID().toString()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _state = MutableStateFlow(CallState.WAKING)
    val state: StateFlow<CallState> = _state

    private val _video = MutableStateFlow<VideoTrack?>(null)
    val video: StateFlow<VideoTrack?> = _video

    /** When the camera started recording (its clock, in ms), or null when not recording. */
    private val _recordingSince = MutableStateFlow<Long?>(null)
    val recordingSince: StateFlow<Long?> = _recordingSince
    private var recordingListener: ValueEventListener? = null

    private var pc: PeerConnection? = null
    private var audioTrack: AudioTrack? = null
    private var muted = false

    private var sessionWritten = false
    private var answerSeen = false
    private var remoteSet = false
    private val pendingLocal = mutableListOf<IceCandidate>()
    private val pendingRemote = mutableListOf<IceCandidate>()

    private var answerListener: ValueEventListener? = null
    private var sessionListener: ValueEventListener? = null
    private var cameraIceListener: ChildEventListener? = null
    private var answerTimeout: Job? = null
    private var disconnectTimer: Job? = null

    @Volatile
    private var closed = false

    fun start() {
        scope.launch {
            try {
                val connection = WebRtc.factory(context).createPeerConnection(WebRtc.rtcConfig(), observer)
                    ?: error("Couldn't create the connection")
                pc = connection
                val recvOnly = RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY)
                connection.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO, recvOnly)
                connection.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO, recvOnly)

                val offer = connection.createOfferAwait()
                connection.setLocalAwait(offer)

                // If this phone disappears, Firebase removes the request and the camera sleeps again.
                callRef.onDisconnect().removeValue()
                callRef.setValue(
                    mapOf(
                        "sessionId" to sessionId,
                        "viewer" to "android",
                        "offer" to offer.toMap(),
                        "lens" to initialLens,
                        "startedAt" to ServerValue.TIMESTAMP,
                    )
                ).await()
                sessionWritten = true
                pendingLocal.forEach { pushLocal(it) }
                pendingLocal.clear()

                listenForAnswer(connection)
                listenForCameraRoutes(connection)
                listenForTakeover()
                listenForRecording()

                answerTimeout = scope.launch {
                    delay(25_000)
                    if (!answerSeen) fail(CallState.NO_ANSWER)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Live view failed to start", e)
                fail(CallState.FAILED)
            }
        }
    }

    fun setLens(lens: String) {
        if (!closed) callRef.child("lens").setValue(lens)
    }

    /** Asks the camera to start or stop recording. */
    fun setRecording(on: Boolean) {
        if (!closed) callRef.child("record").setValue(on)
    }

    private fun listenForRecording() {
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                _recordingSince.value = if (snapshot.child("state").value == "recording") {
                    (snapshot.child("startedAt").value as? Number)?.toLong() ?: System.currentTimeMillis()
                } else null
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        callRef.child("recordingState").addValueEventListener(listener)
        recordingListener = listener
    }

    fun setMuted(value: Boolean) {
        muted = value
        audioTrack?.setEnabled(!value)
    }

    private fun pushLocal(candidate: IceCandidate) {
        callRef.child("viewerIce").push().setValue(candidate.toMap())
    }

    private fun listenForAnswer(connection: PeerConnection) {
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (answerSeen || closed) return
                val answer = Signaling.sdpFrom(snapshot) ?: return
                answerSeen = true
                _state.value = CallState.CONNECTING
                scope.launch {
                    try {
                        connection.setRemoteAwait(answer)
                        remoteSet = true
                        pendingRemote.forEach { connection.addIceCandidate(it) }
                        pendingRemote.clear()
                        // The camera answered; if no route connects within 30 s, the network is blocking it.
                        answerTimeout?.cancel()
                        answerTimeout = scope.launch {
                            delay(30_000)
                            if (_state.value != CallState.LIVE) fail(CallState.FAILED)
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Couldn't use the camera's answer", e)
                        fail(CallState.FAILED)
                    }
                }
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        callRef.child("answer").addValueEventListener(listener)
        answerListener = listener
    }

    private fun listenForCameraRoutes(connection: PeerConnection) {
        val listener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                val candidate = Signaling.iceFrom(snapshot) ?: return
                if (remoteSet) connection.addIceCandidate(candidate) else pendingRemote += candidate
            }
            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onChildRemoved(snapshot: DataSnapshot) {}
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }
        callRef.child("cameraIce").addChildEventListener(listener)
        cameraIceListener = listener
    }

    /** Another viewer opened the same camera, which replaces this one. */
    private fun listenForTakeover() {
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val current = snapshot.value as? String
                if (current != null && current != sessionId) fail(CallState.TAKEN_OVER, removeRequest = false)
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        callRef.child("sessionId").addValueEventListener(listener)
        sessionListener = listener
    }

    private val observer = object : PeerConnection.Observer {
        override fun onIceCandidate(candidate: IceCandidate) {
            scope.launch { if (sessionWritten) pushLocal(candidate) else pendingLocal += candidate }
        }

        override fun onTrack(transceiver: RtpTransceiver) {
            when (val track = transceiver.receiver.track()) {
                is VideoTrack -> scope.launch { _video.value = track }
                is AudioTrack -> scope.launch {
                    audioTrack = track
                    track.setEnabled(!muted)
                }
            }
        }

        override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
            scope.launch {
                when (newState) {
                    PeerConnection.PeerConnectionState.CONNECTED -> {
                        disconnectTimer?.cancel()
                        answerTimeout?.cancel()
                        _state.value = CallState.LIVE
                    }
                    PeerConnection.PeerConnectionState.DISCONNECTED -> {
                        _state.value = CallState.RECONNECTING
                        disconnectTimer?.cancel()
                        disconnectTimer = scope.launch {
                            delay(20_000)
                            fail(CallState.FAILED)
                        }
                    }
                    PeerConnection.PeerConnectionState.FAILED -> fail(CallState.FAILED)
                    else -> {}
                }
            }
        }

        override fun onSignalingChange(state: PeerConnection.SignalingState) {}
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {}
        override fun onIceConnectionReceivingChange(receiving: Boolean) {}
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {}
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) {}
        override fun onAddStream(stream: MediaStream) {}
        override fun onRemoveStream(stream: MediaStream) {}
        override fun onDataChannel(channel: DataChannel) {}
        override fun onRenegotiationNeeded() {}
        override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {}
    }

    private fun fail(state: CallState, removeRequest: Boolean = true) {
        if (closed) return
        release(removeRequest)
        _state.value = state
    }

    /** Ends the live view and lets the camera go back to standby. */
    fun close() {
        if (closed) return
        release(removeRequest = true)
        _state.value = CallState.ENDED
    }

    private fun release(removeRequest: Boolean) {
        closed = true
        answerTimeout?.cancel()
        disconnectTimer?.cancel()
        answerListener?.let { callRef.child("answer").removeEventListener(it) }
        sessionListener?.let { callRef.child("sessionId").removeEventListener(it) }
        cameraIceListener?.let { callRef.child("cameraIce").removeEventListener(it) }
        recordingListener?.let { callRef.child("recordingState").removeEventListener(it) }
        _recordingSince.value = null
        callRef.onDisconnect().cancel()
        if (removeRequest) {
            // Only remove the request if it is still ours.
            callRef.child("sessionId").get().addOnSuccessListener { snap ->
                if (snap.value == sessionId) callRef.removeValue()
            }
        }
        _video.value = null
        audioTrack = null
        runCatching { pc?.dispose() }
        pc = null
        scope.cancel()
    }

    private companion object {
        const val TAG = "ViewerCall"
    }
}
