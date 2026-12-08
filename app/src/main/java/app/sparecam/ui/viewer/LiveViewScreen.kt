package app.sparecam.ui.viewer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.sparecam.data.Account
import app.sparecam.data.CameraDevice
import app.sparecam.data.Devices
import app.sparecam.live.CallState
import app.sparecam.live.Signaling
import app.sparecam.live.ViewerCall
import app.sparecam.live.WebRtc
import app.sparecam.ui.BlueTopBar
import app.sparecam.ui.StatusLine
import app.sparecam.ui.theme.SpareColors
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveViewScreen(cameraId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val uid = Account.uid
    val cameraFlow = remember(uid, cameraId) {
        if (uid == null) emptyFlow<CameraDevice?>()
        else Devices.cameras(uid).map { list -> list.firstOrNull { it.id == cameraId } }.catch { emit(null) }
    }
    val camera by cameraFlow.collectAsState(initial = null)

    var lens by remember { mutableStateOf(Signaling.Lens.BACK) }
    var muted by remember { mutableStateOf(false) }
    var fullScreen by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }

    // One call per attempt; leaving the screen ends it and the camera sleeps again.
    val call = remember(uid, cameraId, attempt) {
        uid?.let { ViewerCall(context, it, cameraId, lens) }
    }
    DisposableEffect(call) {
        call?.start()
        call?.setMuted(muted)
        onDispose { call?.close() }
    }
    val noState = remember { MutableStateFlow(CallState.FAILED) }
    val noVideo = remember { MutableStateFlow<VideoTrack?>(null) }
    val state by (call?.state ?: noState).collectAsState()
    val video by (call?.video ?: noVideo).collectAsState()

    val renderer = remember {
        SurfaceViewRenderer(context).apply {
            init(WebRtc.eglBase.eglBaseContext, null)
            setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
            setEnableHardwareScaler(true)
            keepScreenOn = true
        }
    }
    DisposableEffect(Unit) {
        onDispose { renderer.release() }
    }
    DisposableEffect(video) {
        val track = video
        runCatching { track?.addSink(renderer) }
        onDispose { runCatching { track?.removeSink(renderer) } }
    }

    // One video view that stays in place; full screen only changes its size.
    Column(Modifier.fillMaxSize().background(if (fullScreen) Color.Black else Color.White)) {
        if (!fullScreen) BlueTopBar(camera?.name ?: "Live view", onBack = onBack)

        Box(
            if (fullScreen) Modifier.fillMaxSize().background(Color.Black)
            else Modifier.fillMaxWidth().aspectRatio(4f / 3f).background(Color(0xFF111316)),
            contentAlignment = Alignment.Center,
        ) {
            AndroidView(factory = { renderer }, modifier = Modifier.fillMaxSize())
            if (state != CallState.LIVE) {
                StateOverlay(state, onRetry = { attempt++ })
            } else if (!fullScreen) {
                Row(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp)
                        .background(Color(0xCC0E1012), RoundedCornerShape(14.dp))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(8.dp).background(Color(0xFF3DDC84), CircleShape))
                    Text("Live", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (fullScreen) {
                IconButton(
                    onClick = { fullScreen = false },
                    modifier = Modifier.align(Alignment.TopEnd).systemBarsPadding().padding(8.dp),
                ) {
                    Icon(Icons.Filled.FullscreenExit, contentDescription = "Exit full screen", tint = Color.White)
                }
            }
        }

        if (!fullScreen) {
        Column(
            Modifier.weight(1f).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            camera?.let { cam ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(cam.model, fontSize = 14.sp, color = SpareColors.TextMuted)
                    StatusLine(cam.status)
                }

                // Only offer the lenses the camera reported in its Camera check.
                val options = buildList {
                    if (cam.lenses?.front != false) add(Signaling.Lens.FRONT to "Front")
                    add(Signaling.Lens.BACK to "Back")
                    if (cam.lenses?.wide == true) add(Signaling.Lens.WIDE to "Wide")
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Lens", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = SpareColors.TextMuted)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        options.forEachIndexed { index, (value, label) ->
                            SegmentedButton(
                                selected = lens == value,
                                onClick = {
                                    lens = value
                                    call?.setLens(value)
                                },
                                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                                colors = SegmentedButtonDefaults.colors(
                                    activeContainerColor = Color(0xFFEAF4FB),
                                    activeContentColor = SpareColors.Blue,
                                ),
                            ) { Text(label) }
                        }
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.Top,
            ) {
                RoundControl(
                    label = if (muted) "Sound off" else "Sound on",
                    onClick = {
                        muted = !muted
                        call?.setMuted(muted)
                    },
                ) {
                    Icon(
                        if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = if (muted) "Turn sound on" else "Turn sound off",
                        tint = SpareColors.Text,
                    )
                }
                RoundControl(label = "Record · next update", enabled = false, onClick = {}) {
                    Icon(Icons.Filled.FiberManualRecord, contentDescription = "Record, coming in the next update", tint = Color(0xFFBDBDBD))
                }
                RoundControl(label = "Full screen", onClick = { fullScreen = true }) {
                    Icon(Icons.Filled.Fullscreen, contentDescription = "Full screen", tint = SpareColors.Text)
                }
            }

            Spacer(Modifier.weight(1f))
            Text(
                "Leaving this screen puts the camera back in standby.",
                fontSize = 13.sp,
                color = SpareColors.TextMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().navigationBarsPadding(),
            )
        }
        }
    }
}

@Composable
private fun StateOverlay(state: CallState, onRetry: () -> Unit) {
    val (message, canRetry, busy) = when (state) {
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
        Modifier.fillMaxSize().background(Color(0xFF111316)).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
    ) {
        if (busy) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
        Text(message, color = Color(0xFFE5E7EB), fontSize = 14.sp, textAlign = TextAlign.Center)
        if (canRetry) {
            OutlinedButton(onClick = onRetry, border = BorderStroke(1.dp, Color(0xFF6B7280))) {
                Text("Try again", color = Color.White)
            }
        }
    }
}

@Composable
private fun RoundControl(
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(
            shape = CircleShape,
            color = if (enabled) SpareColors.Surface else Color(0xFFF3F4F6),
            border = BorderStroke(1.dp, SpareColors.Line),
            modifier = Modifier.size(56.dp),
        ) {
            IconButton(onClick = onClick, enabled = enabled) { icon() }
        }
        Spacer(Modifier.height(0.dp))
        Text(label, fontSize = 12.sp, color = SpareColors.TextMuted, textAlign = TextAlign.Center)
    }
}
