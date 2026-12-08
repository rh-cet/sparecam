package app.sparecam.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sparecam.data.Account
import app.sparecam.data.CameraDevice
import app.sparecam.data.Devices
import app.sparecam.ui.BlueTopBar
import app.sparecam.ui.StatusLine
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map

/** Phase 1 shows the camera's status; Phase 2 puts the live video here. */
@Composable
fun LiveViewScreen(cameraId: String, onBack: () -> Unit) {
    val uid = Account.uid
    val flow = remember(uid, cameraId) {
        if (uid == null) emptyFlow<CameraDevice?>()
        else Devices.cameras(uid).map { list -> list.firstOrNull { it.id == cameraId } }.catch { emit(null) }
    }
    val camera by flow.collectAsState(initial = null)

    Column(Modifier.fillMaxSize().background(Color.White)) {
        BlueTopBar(camera?.name ?: "Live view", onBack = onBack)
        Box(
            Modifier.fillMaxWidth().aspectRatio(4f / 3f).background(Color(0xFF1A1D22)),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Videocam, contentDescription = null, tint = Color(0xFF9CA3AF), modifier = Modifier.size(44.dp))
                Text(
                    "Live video arrives in the next update",
                    color = Color(0xFFD1D5DB),
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            camera?.let {
                Text(it.model, fontSize = 14.sp, color = Color(0xFF6B7280))
                StatusLine(it.status)
            }
        }
    }
}
