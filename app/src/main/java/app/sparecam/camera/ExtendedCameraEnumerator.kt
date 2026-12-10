package app.sparecam.camera

import android.content.Context
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.ExtendedCamera2Capturer

/**
 * WebRTC's camera list plus any hidden cameras [LensCheck] found, so the
 * live view can open a Samsung's ultra-wide lens.
 */
class ExtendedCameraEnumerator(
    private val context: Context,
    private val cameras: List<FoundCamera>,
) : Camera2Enumerator(context) {

    override fun getDeviceNames(): Array<String> =
        (super.getDeviceNames().toList() + cameras.map { it.id }).distinct().toTypedArray()

    override fun createCapturer(
        deviceName: String,
        eventsHandler: CameraVideoCapturer.CameraEventsHandler?,
    ): CameraVideoCapturer = ExtendedCamera2Capturer(context, deviceName, this)
}
