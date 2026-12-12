package app.sparecam.ui.viewer

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Battery1Bar
import androidx.compose.material.icons.filled.Battery2Bar
import androidx.compose.material.icons.filled.Battery3Bar
import androidx.compose.material.icons.filled.Battery4Bar
import androidx.compose.material.icons.filled.Battery5Bar
import androidx.compose.material.icons.filled.Battery6Bar
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.sparecam.data.CameraHealth
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sparecam.data.Account
import app.sparecam.data.CameraDevice
import app.sparecam.data.Devices
import app.sparecam.data.Status
import app.sparecam.ui.BlueTopBar
import app.sparecam.ui.StatusLine
import app.sparecam.ui.theme.SpareColors
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

@Composable
fun ViewerHomeScreen(onOpenLive: (String) -> Unit, onOpenRecordings: (cameraId: String) -> Unit) {
    val uid = Account.uid
    val flow = remember(uid) {
        if (uid == null) emptyFlow<List<CameraDevice>>() else Devices.cameras(uid).catch { emit(emptyList()) }
    }
    val cameras by flow.collectAsState(initial = null)

    Column(Modifier.fillMaxSize().background(Color.White)) {
        BlueTopBar("Your Remote Devices")
        when (val list = cameras) {
            null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = SpareColors.Blue)
            }
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 10.dp, bottom = 20.dp),
            ) {
                items(list, key = { it.id }) { camera ->
                    CameraRow(
                        camera = camera,
                        onLive = { onOpenLive(camera.id) },
                        onRecordings = { onOpenRecordings(camera.id) },
                    )
                }
                item {
                    Text(
                        if (list.isEmpty()) "No cameras yet. Install ZpareCam on another phone, log in and choose Camera."
                        else "To add a camera, install ZpareCam on another phone, log in and choose Camera.",
                        fontSize = 13.sp,
                        color = SpareColors.TextMuted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 24.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CameraRow(camera: CameraDevice, onLive: () -> Unit, onRecordings: () -> Unit) {
    val online = camera.status != Status.OFFLINE
    var menuOpen by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    camera.name,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (online) SpareColors.Text else Color(0xFF4B5563),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                // Only shown while the camera is online, so the numbers are current.
                if (online) camera.health?.let { HealthIcons(it) }
            }
            Text(camera.model, fontSize = 13.sp, color = SpareColors.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            StatusLine(
                camera.status,
                detail = if (!online && camera.lastSeen > 0) {
                    "since " + DateUtils.getRelativeTimeSpanString(camera.lastSeen).toString().lowercase()
                } else null,
            )
        }

        // The pill of round buttons from the mockup.
        Row(
            Modifier
                .background(
                    if (online) SpareColors.PillBlue else SpareColors.PillGrey,
                    RoundedCornerShape(topStart = 34.dp, bottomStart = 34.dp),
                )
                .padding(start = 8.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RoundAction(Icons.Outlined.Videocam, "Open live view of ${camera.name}", SpareColors.Blue, enabled = online, onClick = onLive)
            RoundAction(Icons.Outlined.SmartDisplay, "Recordings from ${camera.name}", SpareColors.Green, onClick = onRecordings)
            Box {
                RoundAction(Icons.Filled.MoreHoriz, "More for ${camera.name}", SpareColors.Blue, onClick = { menuOpen = true })
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    val lenses = camera.lenses
                    if (lenses != null) {
                        val names = listOfNotNull(
                            "Front".takeIf { lenses.front },
                            "Back".takeIf { lenses.back },
                            "Wide".takeIf { lenses.wide },
                        )
                        DropdownMenuItem(
                            text = { Text("Lenses: ${names.joinToString(", ").ifEmpty { "none found" }}", color = SpareColors.TextMuted) },
                            onClick = {},
                            enabled = false,
                        )
                    }
                    DropdownMenuItem(text = { Text("Rename") }, onClick = { menuOpen = false; renaming = true })
                    DropdownMenuItem(text = { Text("Remove from list") }, onClick = { menuOpen = false; confirmRemove = true })
                }
            }
        }
    }

    if (renaming) {
        var newName by remember { mutableStateOf(camera.name) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename camera") },
            text = {
                OutlinedTextField(value = newName, onValueChange = { newName = it.take(30) }, singleLine = true)
            },
            confirmButton = {
                TextButton(
                    enabled = newName.isNotBlank(),
                    onClick = {
                        renaming = false
                        val uid = Account.uid ?: return@TextButton
                        scope.launch { runCatching { Devices.rename(uid, camera.id, newName.trim()) } }
                    },
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove ${camera.name}?") },
            text = { Text("It disappears from your list. If that phone is still in standby, it comes back the next time it connects.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = false
                    val uid = Account.uid ?: return@TextButton
                    scope.launch { runCatching { Devices.remove(uid, camera.id) } }
                }) { Text("Remove", color = SpareColors.Red) }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun RoundAction(
    icon: ImageVector,
    label: String,
    tint: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = if (enabled) Color.White else Color(0xFFF3F4F6),
        modifier = Modifier.size(44.dp),
    ) {
        IconButton(onClick = onClick, enabled = enabled) {
            Icon(
                icon,
                contentDescription = label,
                tint = if (enabled) tint else Color(0xFF9CA3AF),
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

/** Battery, Wi-Fi or mobile data, and whether the camera and mic are in use. */
@Composable
private fun HealthIcons(health: CameraHealth) {
    val iconSize = Modifier.size(16.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        health.battery?.let { level ->
            val low = level <= 15 && !health.charging
            val color = if (low) SpareColors.Red else SpareColors.TextMuted
            Row(
                Modifier.semantics(mergeDescendants = true) {
                    contentDescription = "Battery $level%" + if (health.charging) ", charging" else ""
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(batteryIcon(level, health.charging), contentDescription = null, tint = color, modifier = iconSize)
                Text("$level%", fontSize = 12.sp, color = color, fontWeight = FontWeight.Medium)
            }
        }
        when (health.network) {
            "wifi" -> Icon(Icons.Filled.Wifi, contentDescription = "On Wi-Fi", tint = SpareColors.TextMuted, modifier = iconSize)
            "mobile" -> Icon(Icons.Filled.SignalCellularAlt, contentDescription = "On mobile data", tint = SpareColors.TextMuted, modifier = iconSize)
            else -> Icon(Icons.Filled.WifiOff, contentDescription = "No network", tint = SpareColors.Red, modifier = iconSize)
        }
        // Like Android's own privacy dots: these appear only while the camera or mic is on.
        if (health.cameraInUse) {
            Icon(Icons.Filled.Videocam, contentDescription = "Camera in use", tint = SpareColors.Green, modifier = iconSize)
        }
        if (health.micInUse) {
            Icon(Icons.Filled.Mic, contentDescription = "Microphone in use", tint = SpareColors.Green, modifier = iconSize)
        }
    }
}

private fun batteryIcon(level: Int, charging: Boolean): ImageVector = when {
    charging -> Icons.Filled.BatteryChargingFull
    level <= 15 -> Icons.Filled.BatteryAlert
    level >= 95 -> Icons.Filled.BatteryFull
    level >= 80 -> Icons.Filled.Battery6Bar
    level >= 65 -> Icons.Filled.Battery5Bar
    level >= 50 -> Icons.Filled.Battery4Bar
    level >= 35 -> Icons.Filled.Battery3Bar
    level >= 20 -> Icons.Filled.Battery2Bar
    else -> Icons.Filled.Battery1Bar
}
