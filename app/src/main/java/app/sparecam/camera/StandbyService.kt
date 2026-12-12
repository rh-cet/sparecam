package app.sparecam.camera

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import app.sparecam.Notifications
import app.sparecam.data.Account
import app.sparecam.data.Devices
import app.sparecam.data.Prefs
import app.sparecam.data.Status
import app.sparecam.live.Signaling
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Keeps the camera phone in standby: camera and mic stay off, and one small
 * Firebase connection marks the camera as "standby" while it is reachable.
 * If the connection drops, Firebase marks it "offline" on its own.
 *
 * When a viewer opens this camera (a new sessionId under calls/<cameraId>),
 * it starts a [CameraStreamer]; when the viewer leaves, it goes back to standby.
 */
class StandbyService : Service() {

    private var deviceRef: DatabaseReference? = null
    private var callRef: DatabaseReference? = null
    private var connectedRef: DatabaseReference? = null
    private var connectedListener: ValueEventListener? = null
    private var nameListener: ValueEventListener? = null
    private var sessionListener: ValueEventListener? = null
    private var lensListener: ValueEventListener? = null
    private var recordListener: ValueEventListener? = null
    private var recording: RecordingController? = null
    private var streamer: CameraStreamer? = null
    private var wakeLock: PowerManager.WakeLock? = null

    // Battery, network and camera/mic use, shown next to the camera's name on viewers.
    private val mainHandler = Handler(Looper.getMainLooper())
    private var batteryReceiver: BroadcastReceiver? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var batteryPercent: Int? = null
    private var charging = false
    private var network = "none"
    private var lastHealth: Map<String, Any?>? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prefs = Prefs(this)
        val uid = Account.uid
        if (uid == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!enterForeground(prefs.cameraName)) {
            // Android refused to start the camera service from the background,
            // for example when the system restarts it. Ask the person to reopen the app.
            Notifications.restartReminder(this, prefs.cameraName)
            stopSelf()
            return START_NOT_STICKY
        }
        Notifications.clearReminder(this)
        goOnline(uid, prefs.deviceId)
        _running.value = true
        return START_STICKY
    }

    private fun enterForeground(cameraName: String): Boolean {
        val notification = Notifications.standby(this, cameraName)
        return try {
            if (Build.VERSION.SDK_INT >= 30) {
                startForeground(
                    Notifications.ID_STANDBY,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                )
            } else {
                startForeground(Notifications.ID_STANDBY, notification)
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Could not start standby in the foreground", e)
            false
        }
    }

    private fun goOnline(uid: String, deviceId: String) {
        if (connectedListener != null) return
        val db = FirebaseDatabase.getInstance()
        val me = Devices.ref(uid).child(deviceId)
        deviceRef = me
        val connected = db.getReference(".info/connected")
        connectedRef = connected
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (snapshot.value == true) {
                    // Firebase runs these on its servers if this phone disappears.
                    me.child("status").onDisconnect().setValue(Status.OFFLINE)
                    me.child("lastSeen").onDisconnect().setValue(ServerValue.TIMESTAMP)
                    // Send the battery and network again after reconnecting.
                    lastHealth = null
                    pushHealth()
                    me.updateChildren(
                        mapOf(
                            "role" to "camera",
                            "model" to Devices.phoneModel(),
                            "status" to if (streamer != null) Status.LIVE else Status.STANDBY,
                            "lastSeen" to ServerValue.TIMESTAMP,
                        )
                    )
                    // Keep the lens list current, so viewers offer Wide when this phone has it.
                    val lenses = LensCheck.run(this@StandbyService).toLenses()
                    me.child("lenses").setValue(
                        mapOf("front" to lenses.front, "back" to lenses.back, "wide" to lenses.wide)
                    )
                    // If a viewer removed this camera from its list, put the name back.
                    me.child("name").get().addOnSuccessListener { snap ->
                        if (!snap.exists()) me.child("name").setValue(Prefs(this@StandbyService).cameraName)
                    }
                }
            }

            override fun onCancelled(error: DatabaseError) {
                Log.w(TAG, "Connection listener cancelled: ${error.message}")
            }
        }
        connected.addValueEventListener(listener)
        connectedListener = listener

        // A viewer can rename this camera; keep the local copy and the notification in step.
        val names = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val newName = snapshot.value as? String ?: return
                val prefs = Prefs(this@StandbyService)
                if (newName != prefs.cameraName) {
                    prefs.cameraName = newName
                    refreshNotification()
                }
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        me.child("name").addValueEventListener(names)
        nameListener = names

        recording = RecordingController(this, uid, deviceId).also { it.uploadPending() }
        startHealthReports()
        listenForViewers(uid, deviceId)
    }

    private fun listenForViewers(uid: String, deviceId: String) {
        val call = Signaling.call(uid, deviceId)
        callRef = call

        val sessions = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val sessionId = snapshot.value as? String
                val current = streamer
                if (sessionId == null) {
                    current?.stop()
                    return
                }
                if (current?.sessionId == sessionId) return
                current?.stop()
                call.get().addOnSuccessListener { node ->
                    if (node.child("sessionId").value != sessionId) return@addOnSuccessListener
                    val offer = Signaling.sdpFrom(node.child("offer")) ?: return@addOnSuccessListener
                    val lens = node.child("lens").value as? String ?: Signaling.Lens.BACK
                    startStreaming(uid, deviceId, sessionId, offer, lens)
                }
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        call.child("sessionId").addValueEventListener(sessions)
        sessionListener = sessions

        val lenses = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val lens = snapshot.value as? String ?: return
                streamer?.switchLens(lens)
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        call.child("lens").addValueEventListener(lenses)
        lensListener = lenses

        // A viewer pressed Record or Stop.
        val records = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val wanted = snapshot.value == true
                val controller = recording ?: return
                if (wanted && !controller.isRecording) {
                    streamer?.localVideo?.let { controller.start(it) }
                } else if (!wanted && controller.isRecording) {
                    controller.stop()
                }
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        call.child("record").addValueEventListener(records)
        recordListener = records
    }

    private fun startStreaming(
        uid: String,
        deviceId: String,
        sessionId: String,
        offer: org.webrtc.SessionDescription,
        lens: String,
    ) {
        val s = CameraStreamer(
            this, uid, deviceId, sessionId,
            onStopping = { recording?.stop() },
        ) { ended ->
            if (streamer === ended) {
                streamer = null
                onStreamingChanged(false)
            }
        }
        streamer = s
        onStreamingChanged(true)
        s.start(offer, lens)
    }

    private fun onStreamingChanged(live: Boolean) {
        deviceRef?.updateChildren(
            mapOf(
                "status" to if (live) Status.LIVE else Status.STANDBY,
                "lastSeen" to ServerValue.TIMESTAMP,
            )
        )
        if (live) {
            if (wakeLock == null) {
                wakeLock = getSystemService(PowerManager::class.java)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ZpareCam:live")
                    .apply { acquire(4 * 60 * 60 * 1000L) }
            }
        } else {
            wakeLock?.let { if (it.isHeld) it.release() }
            wakeLock = null
        }
        _live.value = live
        pushHealth()
        refreshNotification()
    }

    private fun refreshNotification() {
        val name = Prefs(this).cameraName
        val n = if (streamer != null) Notifications.live(this, name) else Notifications.standby(this, name)
        getSystemService(NotificationManager::class.java).notify(Notifications.ID_STANDBY, n)
    }

    private fun startHealthReports() {
        if (batteryReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                if (level >= 0 && scale > 0) batteryPercent = level * 100 / scale
                charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
                pushHealth()
            }
        }
        // Battery updates are a system broadcast; Android delivers them even to a "not exported" receiver.
        ContextCompat.registerReceiver(this, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        batteryReceiver = receiver

        val cm = getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(net: Network, caps: NetworkCapabilities) {
                val type = when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "wifi"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile"
                    else -> "none"
                }
                mainHandler.post {
                    network = type
                    pushHealth()
                }
            }

            override fun onLost(net: Network) {
                mainHandler.post {
                    network = "none"
                    pushHealth()
                }
            }
        }
        runCatching { cm.registerDefaultNetworkCallback(callback) }
        networkCallback = callback
    }

    /** Writes the camera's health only when something changed, to keep traffic tiny. */
    private fun pushHealth() {
        val me = deviceRef ?: return
        val inUse = streamer != null
        val health = mapOf<String, Any?>(
            "battery" to batteryPercent,
            "charging" to charging,
            "network" to network,
            "camera" to inUse,
            "mic" to inUse,
        )
        if (health == lastHealth) return
        lastHealth = health
        me.child("health").setValue(health)
    }

    override fun onDestroy() {
        batteryReceiver?.let { runCatching { unregisterReceiver(it) } }
        batteryReceiver = null
        networkCallback?.let { cb ->
            runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(cb) }
        }
        networkCallback = null
        deviceRef?.child("health")?.child("camera")?.setValue(false)
        deviceRef?.child("health")?.child("mic")?.setValue(false)
        streamer?.stop()
        streamer = null
        connectedListener?.let { connectedRef?.removeEventListener(it) }
        connectedListener = null
        nameListener?.let { deviceRef?.child("name")?.removeEventListener(it) }
        nameListener = null
        sessionListener?.let { callRef?.child("sessionId")?.removeEventListener(it) }
        sessionListener = null
        lensListener?.let { callRef?.child("lens")?.removeEventListener(it) }
        lensListener = null
        recordListener?.let { callRef?.child("record")?.removeEventListener(it) }
        recordListener = null
        recording?.release()
        recording = null
        deviceRef?.let { me ->
            me.child("status").onDisconnect().cancel()
            me.child("lastSeen").onDisconnect().cancel()
            me.updateChildren(mapOf("status" to Status.OFFLINE, "lastSeen" to ServerValue.TIMESTAMP))
        }
        deviceRef = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        _running.value = false
        _live.value = false
        super.onDestroy()
    }

    companion object {
        private const val TAG = "StandbyService"

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running

        private val _live = MutableStateFlow(false)
        /** True while a viewer is watching this camera. */
        val live: StateFlow<Boolean> = _live

        fun start(context: Context) {
            Prefs(context).standbyWanted = true
            ContextCompat.startForegroundService(context, Intent(context, StandbyService::class.java))
        }

        fun stop(context: Context) {
            Prefs(context).standbyWanted = false
            context.stopService(Intent(context, StandbyService::class.java))
        }
    }
}
