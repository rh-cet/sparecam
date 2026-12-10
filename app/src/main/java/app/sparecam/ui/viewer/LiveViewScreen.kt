package app.sparecam.ui.viewer

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.media.AudioManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.sparecam.data.Account
import app.sparecam.data.CameraDevice
import app.sparecam.data.Devices
import app.sparecam.data.Status
import app.sparecam.drive.DriveAccess
import app.sparecam.drive.rememberDriveAuthorizer
import app.sparecam.live.CallState
import app.sparecam.live.Signaling
import app.sparecam.live.ViewerCall
import app.sparecam.live.WebRtc
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

private val BarColor = Color(0xD90E1012)
private val RecRed = Color(0xFFFF5C5C)

/**
 * Live view, full screen. Tap the picture to show or hide the controls:
 * a top bar (back, camera name, Live and REC) and a bottom bar
 * (Lens, Record, Sound, More).
 */
@Composable
fun LiveViewScreen(
    cameraId: String,
    onBack: () -> Unit,
    onSwitchCamera: (String) -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val uid = Account.uid

    val camerasFlow = remember(uid) {
        if (uid == null) emptyFlow<List<CameraDevice>>() else Devices.cameras(uid).catch { emit(emptyList()) }
    }
    val cameras by camerasFlow.collectAsState(initial = emptyList())
    val camera = cameras.firstOrNull { it.id == cameraId }

    var lens by remember { mutableStateOf(Signaling.Lens.BACK) }
    var muted by remember { mutableStateOf(false) }
    var fill by remember { mutableStateOf(false) }
    var landscape by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }

    // Full screen: hide the status and navigation bars; volume keys control media volume.
    DisposableEffect(Unit) {
        val activity = context.findActivity()
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        activity?.volumeControlStream = AudioManager.STREAM_MUSIC
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            activity?.volumeControlStream = AudioManager.USE_DEFAULT_STREAM_TYPE
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    LaunchedEffect(landscape) {
        context.findActivity()?.requestedOrientation =
            if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    // One call per attempt; leaving the screen ends it and the camera sleeps again.
    val call = remember(uid, cameraId, attempt) { uid?.let { ViewerCall(context, it, cameraId, lens) } }
    DisposableEffect(call) {
        call?.start()
        call?.setMuted(muted)
        onDispose { call?.close() }
    }
    val noState = remember { MutableStateFlow(CallState.FAILED) }
    val noVideo = remember { MutableStateFlow<VideoTrack?>(null) }
    val noRecording = remember { MutableStateFlow<Long?>(null) }
    val state by (call?.state ?: noState).collectAsState()
    val video by (call?.video ?: noVideo).collectAsState()
    val recordingSince by (call?.recordingSince ?: noRecording).collectAsState()

    val renderer = remember {
        SurfaceViewRenderer(context).apply {
            init(WebRtc.eglBase.eglBaseContext, null)
            setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
            setEnableHardwareScaler(true)
            keepScreenOn = true
        }
    }
    DisposableEffect(Unit) { onDispose { renderer.release() } }
    DisposableEffect(video) {
        val track = video
        runCatching { track?.addSink(renderer) }
        onDispose { runCatching { track?.removeSink(renderer) } }
    }
    LaunchedEffect(fill) {
        renderer.setScalingType(
            if (fill) RendererCommon.ScalingType.SCALE_ASPECT_FILL else RendererCommon.ScalingType.SCALE_ASPECT_FIT
        )
    }

    // ----- Recording -----
    val scope = rememberCoroutineScope()
    val authorizer = rememberDriveAuthorizer()
    var recordBusy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(recordingSince) {
        recordBusy = false
        while (recordingSince != null) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    LaunchedEffect(message) {
        if (message != null) {
            delay(5000)
            message = null
        }
    }

    fun toggleRecording() {
        message = null
        if (recordingSince != null) {
            call?.setRecording(false)
            return
        }
        val id = uid ?: return
        recordBusy = true
        // Refresh the Drive permission first, so the camera can upload when it finishes.
        authorizer.request { token ->
            if (token == null) {
                recordBusy = false
                message = "Couldn't get access to Google Drive. Connect it in the Me tab and try again."
            } else {
                scope.launch {
                    runCatching { DriveAccess.saveToken(id, token) }
                    call?.setRecording(true)
                    delay(10_000)
                    if (recordBusy && recordingSince == null) {
                        recordBusy = false
                        message = "The camera didn't start recording. Try again."
                    }
                }
            }
        }
    }

    // ----- Controls that hide themselves -----
    var controlsVisible by remember { mutableStateOf(true) }
    var lensMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var touched by remember { mutableLongStateOf(0L) }
    LaunchedEffect(controlsVisible, touched, state, lensMenu, moreMenu) {
        if (controlsVisible && state == CallState.LIVE && !lensMenu && !moreMenu) {
            delay(4000)
            controlsVisible = false
        }
    }
    fun touch() {
        touched = System.currentTimeMillis()
    }

    val lensOptions = buildList {
        if (camera?.lenses?.front != false) add(Signaling.Lens.FRONT to "Front")
        add(Signaling.Lens.BACK to "Back")
        if (camera?.lenses?.wide == true) add(Signaling.Lens.WIDE to "Wide")
    }
    val lensLabel = lensOptions.firstOrNull { it.first == lens }?.second ?: "Back"
    val live = state == CallState.LIVE
    val recording = recordingSince != null

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { renderer }, modifier = Modifier.fillMaxSize())

        // Tapping the picture shows or hides the controls.
        Box(
            Modifier
                .fillMaxSize()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    controlsVisible = !controlsVisible
                    touch()
                }
        )

        if (!live) {
            StateOverlay(state, onRetry = { attempt++ }, modifier = Modifier.align(Alignment.Center))
        }

        // REC stays on screen even when the controls are hidden.
        if (recording && !controlsVisible) {
            RecBadge(now - (recordingSince ?: now), Modifier.align(Alignment.TopEnd).systemBarsPadding().padding(12.dp))
        }

        AnimatedVisibility(
            visible = controlsVisible || !live,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(BarColor)
                    .systemBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        camera?.name ?: "Live view",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    camera?.let { Text(it.model, color = Color(0xFFB8BEC6), fontSize = 12.sp, maxLines = 1) }
                }
                if (live) Chip("Live", Color(0xFF3DDC84))
                if (recording) RecBadge(now - (recordingSince ?: now), Modifier.padding(end = 8.dp))
            }
        }

        AnimatedVisibility(
            visible = controlsVisible || !live,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Column(Modifier.fillMaxWidth()) {
                message?.let {
                    Text(
                        it,
                        color = Color.White,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(12.dp)
                            .background(Color(0xE6B42318), RoundedCornerShape(10.dp))
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(BarColor)
                        .systemBarsPadding()
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    // Lens
                    Box {
                        BarButton(Icons.Filled.Cameraswitch, lensLabel, enabled = live) {
                            lensMenu = true
                            touch()
                        }
                        DropdownMenu(expanded = lensMenu, onDismissRequest = { lensMenu = false }) {
                            lensOptions.forEach { (value, label) ->
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    leadingIcon = {
                                        if (value == lens) Icon(Icons.Filled.Check, contentDescription = null)
                                    },
                                    onClick = {
                                        lensMenu = false
                                        lens = value
                                        call?.setLens(value)
                                        touch()
                                    },
                                )
                            }
                        }
                    }

                    // Record
                    BarButton(
                        icon = if (recording) Icons.Filled.Stop else Icons.Filled.FiberManualRecord,
                        label = when {
                            recording -> "Stop"
                            recordBusy -> "Starting…"
                            else -> "Record"
                        },
                        tint = RecRed,
                        enabled = live && !recordBusy,
                    ) {
                        toggleRecording()
                        touch()
                    }

                    // Sound
                    BarButton(
                        icon = if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        label = if (muted) "Sound off" else "Sound on",
                    ) {
                        muted = !muted
                        call?.setMuted(muted)
                        touch()
                    }

                    // More
                    Box {
                        BarButton(Icons.Filled.MoreHoriz, "More") {
                            moreMenu = true
                            touch()
                        }
                        DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(if (fill) "Fit whole picture" else "Fill the screen") },
                                leadingIcon = { Icon(Icons.Outlined.ZoomOutMap, contentDescription = null) },
                                onClick = {
                                    moreMenu = false
                                    fill = !fill
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(if (landscape) "Turn with the phone" else "Keep in landscape") },
                                leadingIcon = { Icon(Icons.Outlined.ScreenRotation, contentDescription = null) },
                                onClick = {
                                    moreMenu = false
                                    landscape = !landscape
                                },
                            )
                            val others = cameras.filter { it.id != cameraId && it.status != Status.OFFLINE }
                            if (others.isNotEmpty()) {
                                HorizontalDivider()
                                others.forEach { other ->
                                    DropdownMenuItem(
                                        text = { Text("Watch ${other.name}") },
                                        leadingIcon = { Icon(Icons.Outlined.Videocam, contentDescription = null) },
                                        onClick = {
                                            moreMenu = false
                                            onSwitchCamera(other.id)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BarButton(
    icon: ImageVector,
    label: String,
    tint: Color = Color.White,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val color = if (enabled) tint else Color(0xFF6B7280)
    Column(
        Modifier
            .widthIn(min = 72.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(26.dp))
        Text(label, color = if (enabled) Color.White else Color(0xFF6B7280), fontSize = 12.sp)
    }
}

@Composable
private fun Chip(text: String, dot: Color) {
    Row(
        Modifier
            .background(Color(0x33FFFFFF), RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(8.dp).background(dot, CircleShape))
        Text(text, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun RecBadge(elapsedMs: Long, modifier: Modifier = Modifier) {
    Row(
        modifier
            .background(Color(0xCC3A1517), RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(8.dp).background(RecRed, CircleShape))
        Text("REC " + elapsed(elapsedMs), color = Color(0xFFFFB4B4), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun StateOverlay(state: CallState, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val (text, canRetry, busy) = when (state) {
        CallState.WAKING -> Triple("Waking the camera…", false, true)
        CallState.CONNECTING -> Triple("Connecting…", false, true)
        CallState.RECONNECTING -> Triple("Connection dropped. Reconnecting…", false, true)
        CallState.NO_ANSWER -> Triple("The camera didn't answer. Check it's in standby and online.", true, false)
        CallState.TAKEN_OVER -> Triple("This camera was opened on another device.", true, false)
        CallState.FAILED -> Triple("Couldn't connect. If you're on mobile data, the relay in the README may be needed.", true, false)
        CallState.ENDED -> Triple("Live view ended.", true, false)
        CallState.LIVE -> Triple("", false, false)
    }
    Column(
        modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (busy) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
        Text(text, color = Color(0xFFE5E7EB), fontSize = 15.sp, textAlign = TextAlign.Center)
        if (canRetry) {
            OutlinedButton(onClick = onRetry, border = BorderStroke(1.dp, Color(0xFF9CA3AF))) {
                Text("Try again", color = Color.White)
            }
        }
        Box(Modifier.height(0.dp))
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** 75 seconds becomes "01:15"; an hour or more becomes "1:02:05". */
private fun elapsed(ms: Long): String {
    val total = (ms.coerceAtLeast(0) / 1000).toInt()
    val h = total / 3600
    val m = (total % 3600) / 60
    val sec = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}
