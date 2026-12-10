package app.sparecam.camera

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import app.sparecam.data.Lenses
import kotlin.math.atan
import kotlin.math.roundToInt

/** One camera the phone lets the app open. */
data class FoundCamera(
    val id: String,
    val front: Boolean,
    val viewDegrees: Int,
    /** True when the phone leaves it out of the normal camera list (common on Samsung). */
    val hidden: Boolean,
)

data class LensReport(
    val front: Boolean,
    val back: Boolean,
    val wide: Boolean,
    /** How wide angle is reached, in words, or why it isn't available. */
    val wideDetail: String,
    val microphone: Boolean,
    val cameras: List<FoundCamera>,
) {
    fun toLenses() = Lenses(front = front, back = back, wide = wide)
}

/**
 * Finds the lenses this phone lets apps use. Some phones, Samsung in
 * particular, leave extra lenses such as the ultra-wide out of the camera list
 * but still let apps open them by number, so a few likely numbers are tried too.
 */
object LensCheck {
    /** A horizontal view wider than this is treated as an ultra-wide lens. */
    const val WIDE_DEGREES = 95.0

    /** Camera numbers phones are known to use for hidden lenses. */
    private val EXTRA_IDS = (0..11).map { it.toString() } + listOf("20", "21", "22", "23", "50", "52", "54", "56")

    fun cameras(context: Context): List<FoundCamera> {
        val manager = context.getSystemService(CameraManager::class.java)
        val listed = try { manager.cameraIdList.toList() } catch (e: Exception) { emptyList() }
        val found = mutableListOf<FoundCamera>()
        for (id in (listed + EXTRA_IDS).distinct()) {
            val c = try { manager.getCameraCharacteristics(id) } catch (e: Exception) { continue }
            if (!isNormalCamera(c)) continue
            val facing = c.get(CameraCharacteristics.LENS_FACING) ?: continue
            if (facing == CameraCharacteristics.LENS_FACING_EXTERNAL) continue
            found += FoundCamera(
                id = id,
                front = facing == CameraCharacteristics.LENS_FACING_FRONT,
                viewDegrees = horizontalView(c).roundToInt(),
                hidden = id !in listed,
            )
        }
        return found
    }

    /** Leaves out depth sensors and other lenses that can't take ordinary pictures. */
    private fun isNormalCamera(c: CameraCharacteristics): Boolean {
        val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: return false
        return caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE)
    }

    /** The back camera with the widest view, if it counts as ultra-wide. */
    fun wideCamera(cameras: List<FoundCamera>): FoundCamera? =
        cameras.filter { !it.front && it.viewDegrees > WIDE_DEGREES }.maxByOrNull { it.viewDegrees }

    /** The main back camera: listed, not ultra-wide. */
    fun mainBackCamera(cameras: List<FoundCamera>): FoundCamera? =
        cameras.firstOrNull { !it.front && !it.hidden && it.viewDegrees <= WIDE_DEGREES }
            ?: cameras.firstOrNull { !it.front && !it.hidden }
            ?: cameras.firstOrNull { !it.front }

    fun frontCamera(cameras: List<FoundCamera>): FoundCamera? =
        cameras.firstOrNull { it.front && !it.hidden } ?: cameras.firstOrNull { it.front }

    fun run(context: Context): LensReport {
        val manager = context.getSystemService(CameraManager::class.java)
        val cameras = cameras(context)
        val wide = wideCamera(cameras)

        var wideByZoom = false
        if (Build.VERSION.SDK_INT >= 30) {
            cameras.filter { !it.front && !it.hidden }.forEach { cam ->
                val range = runCatching {
                    manager.getCameraCharacteristics(cam.id).get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
                }.getOrNull()
                if (range != null && range.lower < 0.95f) wideByZoom = true
            }
        }

        val detail = when {
            wide != null && wide.hidden -> "Found as hidden camera ${wide.id} (${wide.viewDegrees}°). Works on most phones; if it doesn't, live view switches back."
            wide != null -> "Available as camera ${wide.id} (${wide.viewDegrees}°)"
            wideByZoom -> "This phone only offers it by zooming below 1x, which live view can't use yet"
            else -> "This phone doesn't share an ultra-wide lens with apps"
        }
        val mic = context.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)
        return LensReport(
            front = cameras.any { it.front },
            back = cameras.any { !it.front },
            wide = wide != null,
            wideDetail = detail,
            microphone = mic,
            cameras = cameras,
        )
    }

    /** The lens's horizontal field of view in degrees, or 0 if unknown. */
    fun horizontalView(c: CameraCharacteristics): Double {
        val focal = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.minOrNull() ?: return 0.0
        val size = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE) ?: return 0.0
        if (focal <= 0f) return 0.0
        val sensorWidth = maxOf(size.width, size.height).toDouble()
        return Math.toDegrees(2 * atan(sensorWidth / (2 * focal)))
    }
}
