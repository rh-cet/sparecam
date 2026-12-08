package app.sparecam.ui.camera

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.sparecam.camera.StandbyService
import app.sparecam.data.Prefs
import app.sparecam.data.Session
import app.sparecam.ui.BlueTopBar
import app.sparecam.ui.PrimaryButton
import app.sparecam.ui.SecondaryButton
import app.sparecam.ui.theme.SpareColors
import kotlinx.coroutines.launch

@Composable
fun CameraHomeScreen(
    onLensCheck: () -> Unit,
    onFixSetup: () -> Unit,
    onRoleCleared: () -> Unit,
    onLoggedOut: () -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val running by StandbyService.running.collectAsState()
    val live by StandbyService.live.collectAsState()
    var menuOpen by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    val setup = remember(refresh) { CameraPermissions.state(context) }
    val battery = remember(refresh) { batteryPercent(context) }
    val network = remember(refresh) { networkName(context) }

    // Opening the app after a restart brings standby back, if it was on before.
    LaunchedEffect(Unit) {
        if (prefs.standbyWanted && !StandbyService.running.value && CameraPermissions.state(context).camera) {
            StandbyService.start(context)
        }
    }

    Column(Modifier.fillMaxSize().background(Color.White)) {
        BlueTopBar(prefs.cameraName.ifBlank { "Camera" }) {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More options", tint = Color.White)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("Camera check") }, onClick = { menuOpen = false; onLensCheck() })
                    DropdownMenuItem(text = { Text("Setup checklist") }, onClick = { menuOpen = false; onFixSetup() })
                    DropdownMenuItem(text = { Text("Change role") }, onClick = {
                        menuOpen = false
                        scope.launch { Session.changeRole(context); onRoleCleared() }
                    })
                    DropdownMenuItem(text = { Text("Log out") }, onClick = {
                        menuOpen = false
                        scope.launch { Session.logOut(context); onLoggedOut() }
                    })
                }
            }
        }

        Column(
            Modifier.weight(1f).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text("This phone is a camera", fontSize = 13.sp, color = SpareColors.TextMuted)

            val tint = when {
                live -> SpareColors.GreenText
                running -> SpareColors.Blue
                else -> SpareColors.TextMuted
            }
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = if (running) Color(0xFFEAF4FB) else SpareColors.Surface,
                border = BorderStroke(1.dp, if (running) Color(0xFFBFDDF2) else SpareColors.Line),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    Modifier.padding(vertical = 28.dp, horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Box(
                        Modifier.size(112.dp).border(2.dp, tint, CircleShape).background(Color.White, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            when {
                                live -> Icons.Filled.Videocam
                                running -> Icons.Filled.Bedtime
                                else -> Icons.Filled.PowerSettingsNew
                            },
                            contentDescription = null,
                            tint = tint,
                            modifier = Modifier.size(44.dp),
                        )
                    }
                    Text(
                        when {
                            live -> "Live"
                            running -> "Standby"
                            else -> "Off"
                        },
                        fontSize = 28.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tint,
                    )
                    Text(
                        when {
                            live -> "A viewer is watching and listening. Standby returns when they close the live view."
                            running -> "Camera and mic are off. Waiting for a viewer to open this camera."
                            else -> "Viewers can't reach this camera until you start standby."
                        },
                        fontSize = 15.sp,
                        color = SpareColors.TextMuted,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Stat("Battery", battery, Modifier.weight(1f))
                Stat("Network", network, Modifier.weight(1f))
                Stat("Setup", "${setup.doneCount} of 4", Modifier.weight(1f))
            }

            if (!setup.allDone) {
                Text(
                    "Something in the setup checklist was turned off. Open it from the menu so standby keeps working.",
                    fontSize = 13.sp,
                    color = SpareColors.Amber,
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                "You can close the app. Standby keeps running until you stop it or the phone restarts.",
                fontSize = 13.sp,
                color = SpareColors.TextMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Column(Modifier.navigationBarsPadding().padding(20.dp)) {
            if (running) {
                SecondaryButton("Stop standby", onClick = { StandbyService.stop(context) })
            } else {
                PrimaryButton(
                    "Start standby",
                    enabled = setup.camera && setup.microphone,
                    onClick = { StandbyService.start(context) },
                )
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .border(1.dp, SpareColors.Line, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, fontSize = 12.sp, color = SpareColors.TextMuted)
        Text(value, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = SpareColors.Text)
    }
}

private fun batteryPercent(context: Context): String {
    val bm = context.getSystemService(BatteryManager::class.java)
    val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    return if (pct in 0..100) "$pct%" else "–"
}

private fun networkName(context: Context): String {
    val cm = context.getSystemService(ConnectivityManager::class.java)
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return "None"
    return when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
        else -> "Other"
    }
}
