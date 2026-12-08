package app.sparecam.camera

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import app.sparecam.data.Lenses
import kotlin.math.atan

data class LensReport(
    val front: Boolean,
    val back: Boolean,
    val wide: Boolean,
    /** How wide angle is reached, in words, or why it isn't available. */
    val wideDetail: String,
    val microphone: Boolean,
) {
    fun toLenses() = Lenses(front = front, back = back, wide = wide)
}

/**
 * Lists the lenses this phone lets apps use. The live view can switch to an
 * ultra-wide lens only when the phone shares it as its own camera.
 */
object LensCheck {
    /** A horizontal view wider than this is treated as an ultra-wide lens. */
    const val WIDE_DEGREES = 95.0

    fun run(context: Context): LensReport {
        val manager = context.getSystemService(CameraManager::class.java)
        var front = false
        var back = false
        var wideById = false
        var wideByZoom = false

        val ids = try { manager.cameraIdList.toList() } catch (e: Exception) { emptyList() }
        for (id in ids) {
            val c = try { manager.getCameraCharacteristics(id) } catch (e: Exception) { continue }
            when (c.get(CameraCharacteristics.LENS_FACING)) {
                CameraCharacteristics.LENS_FACING_FRONT -> front = true
                CameraCharacteristics.LENS_FACING_BACK -> {
                    back = true
                    if (horizontalView(c) > WIDE_DEGREES) wideById = true
                    if (Build.VERSION.SDK_INT >= 30) {
                        val range = c.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
                        if (range != null && range.lower < 0.95f) wideByZoom = true
                    }
                }
            }
        }

        val detail = when {
            wideById -> "Available as its own camera"
            wideByZoom -> "This phone only offers it by zooming below 1x, which live view can't use yet"
            else -> "This phone doesn't share an ultra-wide lens with apps"
        }
        val mic = context.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)
        return LensReport(front, back, wideById, detail, mic)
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
