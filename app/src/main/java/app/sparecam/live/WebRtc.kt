package app.sparecam.live

import android.content.Context
import android.media.AudioAttributes
import app.sparecam.BuildConfig
import kotlinx.coroutines.suspendCancellableCoroutine
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Receives the camera's microphone audio while a recording is running. */
object AudioTap {
    @Volatile
    var listener: ((JavaAudioDeviceModule.AudioSamples) -> Unit)? = null
}

/** Shared WebRTC setup used by both the camera and the viewer. */
object WebRtc {
    val eglBase: EglBase by lazy { EglBase.create() }

    @Volatile
    private var factory: PeerConnectionFactory? = null

    fun factory(context: Context): PeerConnectionFactory {
        factory?.let { return it }
        return synchronized(this) {
            factory ?: run {
                val app = context.applicationContext
                PeerConnectionFactory.initialize(
                    PeerConnectionFactory.InitializationOptions.builder(app).createInitializationOptions()
                )
                val audio = JavaAudioDeviceModule.builder(app)
                    .setUseHardwareAcousticEchoCanceler(true)
                    .setUseHardwareNoiseSuppressor(true)
                    // Lets the camera's recorder hear the same mic audio that is streamed.
                    .setSamplesReadyCallback { samples -> AudioTap.listener?.invoke(samples) }
                    // Play the camera's sound as media, not as a phone call, so it uses
                    // the media volume and goes to Bluetooth headphones.
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                            .build()
                    )
                    .createAudioDeviceModule()
                PeerConnectionFactory.builder()
                    .setAudioDeviceModule(audio)
                    .setVideoEncoderFactory(DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true))
                    .setVideoDecoderFactory(DefaultVideoDecoderFactory(eglBase.eglBaseContext))
                    .createPeerConnectionFactory()
                    .also { factory = it }
            }
        }
    }

    /** Google's free STUN servers, plus the optional relay set up in GitHub secrets. */
    fun rtcConfig(): PeerConnection.RTCConfiguration {
        val servers = mutableListOf(
            PeerConnection.IceServer.builder(
                listOf("stun:stun.l.google.com:19302", "stun:stun1.l.google.com:19302")
            ).createIceServer()
        )
        val turnUrls = BuildConfig.TURN_URLS.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (turnUrls.isNotEmpty()) {
            servers += PeerConnection.IceServer.builder(turnUrls)
                .setUsername(BuildConfig.TURN_USERNAME)
                .setPassword(BuildConfig.TURN_CREDENTIAL)
                .createIceServer()
        }
        return PeerConnection.RTCConfiguration(servers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }
    }
}

private abstract class SimpleSdpObserver : SdpObserver {
    override fun onCreateSuccess(desc: SessionDescription) {}
    override fun onSetSuccess() {}
    override fun onCreateFailure(error: String?) {}
    override fun onSetFailure(error: String?) {}
}

suspend fun PeerConnection.createOfferAwait(): SessionDescription = suspendCancellableCoroutine { cont ->
    createOffer(object : SimpleSdpObserver() {
        override fun onCreateSuccess(desc: SessionDescription) { cont.resume(desc) }
        override fun onCreateFailure(error: String?) { cont.resumeWithException(IllegalStateException("Offer failed: $error")) }
    }, MediaConstraints())
}

suspend fun PeerConnection.createAnswerAwait(): SessionDescription = suspendCancellableCoroutine { cont ->
    createAnswer(object : SimpleSdpObserver() {
        override fun onCreateSuccess(desc: SessionDescription) { cont.resume(desc) }
        override fun onCreateFailure(error: String?) { cont.resumeWithException(IllegalStateException("Answer failed: $error")) }
    }, MediaConstraints())
}

suspend fun PeerConnection.setLocalAwait(desc: SessionDescription): Unit = suspendCancellableCoroutine { cont ->
    setLocalDescription(object : SimpleSdpObserver() {
        override fun onSetSuccess() { cont.resume(Unit) }
        override fun onSetFailure(error: String?) { cont.resumeWithException(IllegalStateException("Set local failed: $error")) }
    }, desc)
}

suspend fun PeerConnection.setRemoteAwait(desc: SessionDescription): Unit = suspendCancellableCoroutine { cont ->
    setRemoteDescription(object : SimpleSdpObserver() {
        override fun onSetSuccess() { cont.resume(Unit) }
        override fun onSetFailure(error: String?) { cont.resumeWithException(IllegalStateException("Set remote failed: $error")) }
    }, desc)
}
