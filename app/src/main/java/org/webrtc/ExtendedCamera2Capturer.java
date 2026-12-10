package org.webrtc;

import android.content.Context;
import android.hardware.camera2.CameraManager;

/**
 * The same as WebRTC's Camera2Capturer, except that it takes its camera list
 * from the enumerator it is given. ZpareCam passes an enumerator that also
 * includes cameras some phones (Samsung especially) hide from apps, such as
 * the ultra-wide lens. It lives in the org.webrtc package because the class
 * it extends is only visible there.
 */
public class ExtendedCamera2Capturer extends CameraCapturer {
    private final CameraManager cameraManager;

    public ExtendedCamera2Capturer(Context context, String cameraName, CameraEnumerator enumerator) {
        super(cameraName, null, enumerator);
        this.cameraManager = (CameraManager) context.getSystemService(Context.CAMERA_SERVICE);
    }

    @Override
    protected void createCameraSession(CameraSession.CreateSessionCallback createSessionCallback,
            CameraSession.Events events, Context applicationContext,
            SurfaceTextureHelper surfaceTextureHelper, String cameraName, int width, int height,
            int framerate) {
        Camera2Session.create(createSessionCallback, events, applicationContext, cameraManager,
                surfaceTextureHelper, cameraName, width, height, framerate);
    }
}
