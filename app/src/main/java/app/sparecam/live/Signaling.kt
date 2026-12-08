package app.sparecam.live

import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import org.webrtc.IceCandidate
import org.webrtc.SessionDescription

/**
 * How a viewer and a camera find each other, through Firebase:
 *
 * users/<uid>/calls/<cameraId>
 *   sessionId   new random id for each viewing; the camera wakes when it changes
 *   viewer      "android" or "web"
 *   offer       the viewer's connection offer {type, sdp}
 *   answer      the camera's reply {type, sdp}
 *   lens        "front", "back" or "wide"; the camera switches when it changes
 *   viewerIce   network routes from the viewer
 *   cameraIce   network routes from the camera
 *
 * The viewer deletes the whole node when it closes (Firebase also deletes it
 * if the viewer disappears), and the camera goes back to standby.
 * The Mac web viewer (web/app.js) uses the same layout.
 */
object Signaling {
    object Lens {
        const val FRONT = "front"
        const val BACK = "back"
        const val WIDE = "wide"
    }

    fun call(uid: String, cameraId: String): DatabaseReference =
        FirebaseDatabase.getInstance().getReference("users").child(uid).child("calls").child(cameraId)

    fun SessionDescription.toMap(): Map<String, String> =
        mapOf("type" to type.canonicalForm(), "sdp" to description)

    fun sdpFrom(snapshot: DataSnapshot): SessionDescription? {
        val type = snapshot.child("type").value as? String ?: return null
        val sdp = snapshot.child("sdp").value as? String ?: return null
        return SessionDescription(SessionDescription.Type.fromCanonicalForm(type), sdp)
    }

    fun IceCandidate.toMap(): Map<String, Any> =
        mapOf("candidate" to sdp, "sdpMid" to (sdpMid ?: ""), "sdpMLineIndex" to sdpMLineIndex)

    fun iceFrom(snapshot: DataSnapshot): IceCandidate? {
        val candidate = snapshot.child("candidate").value as? String ?: return null
        if (candidate.isEmpty()) return null
        val mid = snapshot.child("sdpMid").value as? String ?: ""
        val index = (snapshot.child("sdpMLineIndex").value as? Number)?.toInt() ?: 0
        return IceCandidate(mid, index, candidate)
    }
}
