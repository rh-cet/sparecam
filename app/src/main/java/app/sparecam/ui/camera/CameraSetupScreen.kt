package app.sparecam.ui.camera

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.sparecam.camera.LensCheck
import app.sparecam.camera.StandbyService
import app.sparecam.data.Account
import app.sparecam.data.Devices
import app.sparecam.data.Prefs
import app.sparecam.data.Session
import app.sparecam.ui.BlueTopBar
import app.sparecam.ui.PrimaryButton
import app.sparecam.ui.SectionLabel
import app.sparecam.ui.theme.SpareColors
import kotlinx.coroutines.launch

@Composable
fun CameraSetupScreen(onDone: () -> Unit, onLensCheck: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    var name by remember { mutableStateOf(prefs.cameraName) }
    var refresh by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var askedOnce by remember { mutableStateOf(setOf<String>()) }
    val scope = rememberCoroutineScope()

    // Re-check everything whenever the person comes back from a system screen.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    val state = remember(refresh) { CameraPermissions.state(context) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }

    fun ask(permission: String) {
        if (permission in askedOnce && !CameraPermissions.state(context).let {
                when (permission) {
                    Manifest.permission.CAMERA -> it.camera
                    Manifest.permission.RECORD_AUDIO -> it.microphone
                    else -> it.notifications
                }
            }
        ) {
            // Android stops showing the prompt after two refusals; send them to settings instead.
            context.startActivity(CameraPermissions.appSettingsIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else {
            askedOnce = askedOnce + permission
            permissionLauncher.launch(permission)
        }
    }

    Column(Modifier.fillMaxSize().background(Color.White)) {
        BlueTopBar("Set up this camera", onBack = onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            Text(
                "Each item keeps standby working when the app is closed.",
                fontSize = 15.sp,
                color = SpareColors.TextMuted,
            )
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(30) },
                label = { Text("Camera name") },
                placeholder = { Text("Living room") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel("Permissions and settings · ${state.doneCount} of 4 done")
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, SpareColors.Line),
                    color = Color.White,
                ) {
                    Column {
                        ChecklistRow(Icons.Filled.Videocam, "Camera access", null, state.camera, "Allow") {
                            ask(Manifest.permission.CAMERA)
                        }
                        HorizontalDivider(color = SpareColors.Line)
                        ChecklistRow(Icons.Filled.Mic, "Microphone access", null, state.microphone, "Allow") {
                            ask(Manifest.permission.RECORD_AUDIO)
                        }
                        HorizontalDivider(color = SpareColors.Line)
                        ChecklistRow(Icons.Filled.Notifications, "Notifications", "Shows the Standby notice", state.notifications, "Allow") {
                            if (Build.VERSION.SDK_INT >= 33) ask(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        HorizontalDivider(color = SpareColors.Line)
                        ChecklistRow(
                            Icons.Filled.BatteryAlert,
                            "Battery optimisation",
                            "Lets standby run in the background",
                            state.battery,
                            "Turn off",
                        ) {
                            context.startActivity(CameraPermissions.batteryIntent(context))
                        }
                    }
                }
                CameraPermissions.brandGuide()?.let { (brand, uri) ->
                    TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }) {
                        Text("Extra steps for $brand phones", color = SpareColors.Blue)
                    }
                }
            }

            TextButton(onClick = onLensCheck, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text("See which lenses this phone shares", color = SpareColors.Blue, fontWeight = FontWeight.SemiBold)
            }
        }

        Column(
            Modifier
                .navigationBarsPadding()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            error?.let { Text(it, color = SpareColors.Red, fontSize = 14.sp) }
            PrimaryButton(
                text = "Start standby",
                enabled = state.allDone && name.isNotBlank(),
                busy = busy,
                onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        val result = runCatching {
                            Session.becomeCamera(context, name.trim())
                            Account.uid?.let { uid ->
                                Devices.saveLenses(uid, prefs.deviceId, LensCheck.run(context).toLenses())
                            }
                        }
                        busy = false
                        if (result.isSuccess) {
                            prefs.cameraSetupDone = true
                            StandbyService.start(context)
                            onDone()
                        } else {
                            error = "Couldn't save this camera. Check the connection and try again."
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun ChecklistRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    done: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, contentDescription = null, tint = if (done) SpareColors.Text else SpareColors.Amber)
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = SpareColors.Text)
            subtitle?.let { Text(it, fontSize = 12.sp, color = SpareColors.TextMuted) }
        }
        if (done) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = SpareColors.Green, modifier = Modifier.size(18.dp))
                Text("Done", fontSize = 13.sp, color = SpareColors.GreenText, fontWeight = FontWeight.SemiBold)
            }
        } else {
            OutlinedButton(onClick = onAction, shape = RoundedCornerShape(10.dp)) {
                Text(actionLabel, color = SpareColors.Text, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
