package app.sparecam.camera

import android.content.Context
import android.util.Log
import app.sparecam.live.Signaling
import app.sparecam.live.Signaling.toMap
import app.sparecam.live.WebRtc
import app.sparecam.live.createAnswerAwait
import app.sparecam.live.setLocalAwait
import app.sparecam.live.setRemoteAwait
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.RtpParameters
import org.webrtc.RtpReceiver
import org.webrtc.RtpSender
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack

/**
 * One viewing session on the camera phone: opens the chosen lens and the mic,
 * answers the viewer's offer and streams until the viewer leaves or the
 * connection fails. Everything is released in [stop].
 */
class CameraStreamer(
    private val context: Context,
    uid: String,
    cameraId: String,
    val sessionId: String,
    /** Called just before the camera is released, so a recording can be finished first. */
    private val onStopping: (CameraStreamer) -> Unit = {},
    private val onEnded: (CameraStreamer) -> Unit,
) {
    private val callRef = Signaling.call(uid, cameraId)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val cameras = LensCheck.cameras(context)
    private val enumerator = ExtendedCameraEnumerator(context, cameras)

    private var pc: PeerConnection? = null
    private var capturer: CameraVideoCapturer? = null
    private var surfaceHelper: SurfaceTextureHelper? = null
    private var videoSource: VideoSource? = null
    private var audioSource: AudioSource? = null
    private var videoTrack: VideoTrack? = null
    private var audioTrack: AudioTrack? = null
    private var viewerIceListener: ChildEventListener? = null
    private var disconnectTimer: Job? = null
    private var currentLens: String? = null

    @Volatile
    private var stopped = false

    /** The camera's own video, for the recorder. Null until streaming has started. */
    val localVideo: VideoTrack? get() = if (stopped) null else videoTrack

    fun start(offer: SessionDescription, lens: String) {
        scope.launch {
            try {
                val factory = WebRtc.factory(context)

                val device = deviceFor(lens) ?: error("No camera found")
                currentLens = lens
                val helper = SurfaceTextureHelper.create("CameraCapture", WebRtc.eglBase.eglBaseContext)
                surfaceHelper = helper
                val vSource = factory.createVideoSource(false)
                videoSource = vSource
                val cap = enumerator.createCapturer(device, null)
                capturer = cap
                cap.initialize(helper, context, vSource.capturerObserver)
                // Full HD at 30 fps; the stream sends as much of it as the network allows.
                cap.startCapture(CAPTURE_WIDTH, CAPTURE_HEIGHT, 30)
                val vTrack = factory.createVideoTrack("sparecam-video", vSource)
                videoTrack = vTrack

                val aSource = factory.createAudioSource(MediaConstraints())
                audioSource = aSource
                val aTrack = factory.createAudioTrack("sparecam-audio", aSource)
                audioTrack = aTrack

                val connection = factory.createPeerConnection(WebRtc.rtcConfig(), observer)
                    ?: error("Couldn't create the connection")
                pc = connection

                connection.setRemoteAwait(offer)
                // The viewer's offer has receive-only slots; these fill them.
                val videoSender = connection.addTrack(vTrack, listOf("sparecam"))
                connection.addTrack(aTrack, listOf("sparecam"))
                val answer = connection.createAnswerAwait()
                connection.setLocalAwait(answer)
                preferQuality(videoSender)

                // Only answer if this viewer is still the current one.
                val current = callRef.child("sessionId").get().await().value as? String
                if (current != sessionId || stopped) {
                    stop()
                    return@launch
                }
                callRef.child("answer").setValue(answer.toMap()).await()
                listenForViewerRoutes(connection)
            } catch (e: Exception) {
                Log.w(TAG, "Streaming failed to start", e)
                stop()
            }
        }
    }

    fun switchLens(lens: String) {
        if (stopped || lens == currentLens) return
        val cap = capturer ?: return
        val device = deviceFor(lens) ?: return
        val previousLens = currentLens
        currentLens = lens
        cap.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
            override fun onCameraSwitchDone(isFrontCamera: Boolean) {}

            override fun onCameraSwitchError(error: String?) {
                // Some phones list a hidden lens but won't open it; go back to the last one.
                Log.w(TAG, "Couldn't switch to $lens: $error")
                val fallback = previousLens?.let { deviceFor(it) } ?: deviceFor(Signaling.Lens.BACK)
                currentLens = previousLens
                if (fallback != null && !stopped) cap.switchCamera(null, fallback)
            }
        }, device)
    }

    private fun listenForViewerRoutes(connection: PeerConnection) {
        val listener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                Signaling.iceFrom(snapshot)?.let { connection.addIceCandidate(it) }
            }
            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onChildRemoved(snapshot: DataSnapshot) {}
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }
        callRef.child("viewerIce").addChildEventListener(listener)
        viewerIceListener = listener
    }

    /** Front, main back camera, or the back camera with the widest view (hidden ones included). */
    private fun deviceFor(lens: String): String? = when (lens) {
        Signaling.Lens.FRONT -> (LensCheck.frontCamera(cameras) ?: LensCheck.mainBackCamera(cameras))?.id
        Signaling.Lens.WIDE -> (LensCheck.wideCamera(cameras) ?: LensCheck.mainBackCamera(cameras))?.id
        else -> (LensCheck.mainBackCamera(cameras) ?: LensCheck.frontCamera(cameras))?.id
    }

    private val observer = object : PeerConnection.Observer {
        override fun onIceCandidate(candidate: IceCandidate) {
            if (!stopped) callRef.child("cameraIce").push().setValue(candidate.toMap())
        }

        override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
            scope.launch {
                when (newState) {
                    PeerConnection.PeerConnectionState.CONNECTED -> disconnectTimer?.cancel()
                    PeerConnection.PeerConnectionState.DISCONNECTED -> {
                        // Give a shaky network 20 seconds to recover before giving up.
                        disconnectTimer?.cancel()
                        disconnectTimer = scope.launch {
                            delay(20_000)
                            stop()
                        }
                    }
                    PeerConnection.PeerConnectionState.FAILED,
                    PeerConnection.PeerConnectionState.CLOSED -> stop()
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

    /** Releases the camera, mic and connection. Safe to call more than once. */
    fun stop() {
        if (stopped) return
        runCatching { onStopping(this) }
        stopped = true
        disconnectTimer?.cancel()
        viewerIceListener?.let { callRef.child("viewerIce").removeEventListener(it) }
        viewerIceListener = null
        runCatching { capturer?.stopCapture() }
        runCatching { capturer?.dispose() }
        // Same order as Google's WebRTC sample app: the connection first, then the sources.
        runCatching { pc?.dispose() }
        videoTrack = null
        audioTrack = null
        runCatching { videoSource?.dispose() }
        runCatching { audioSource?.dispose() }
        runCatching { surfaceHelper?.dispose() }
        capturer = null
        pc = null
        scope.cancel()
        onEnded(this)
    }

    /**
     * WebRTC's defaults favour smoothness on weak networks by lowering the
     * resolution, which made the picture blurry. Keep full resolution, allow a
     * much higher bitrate, and drop frames instead when the network is busy.
     */
    private fun preferQuality(sender: RtpSender?) {
        if (sender == null) return
        runCatching {
            val params = sender.parameters
            params.degradationPreference = RtpParameters.DegradationPreference.MAINTAIN_RESOLUTION
            params.encodings.forEach { encoding ->
                encoding.maxBitrateBps = MAX_BITRATE
                encoding.minBitrateBps = MIN_BITRATE
                encoding.maxFramerate = 30
            }
            sender.setParameters(params)
        }.onFailure { Log.w(TAG, "Couldn't raise the video quality", it) }
    }

    private companion object {
        const val TAG = "CameraStreamer"
        const val CAPTURE_WIDTH = 1920
        const val CAPTURE_HEIGHT = 1080
        const val MAX_BITRATE = 4_000_000
        const val MIN_BITRATE = 600_000
    }
}
