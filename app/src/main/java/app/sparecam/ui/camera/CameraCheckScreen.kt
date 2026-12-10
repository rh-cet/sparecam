package app.sparecam.ui.camera

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sparecam.camera.LensCheck
import app.sparecam.data.Account
import app.sparecam.data.Devices
import app.sparecam.data.Prefs
import app.sparecam.data.Role
import app.sparecam.ui.BlueTopBar
import app.sparecam.ui.SecondaryButton
import app.sparecam.ui.theme.SpareColors

@Composable
fun CameraCheckScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var run by remember { mutableIntStateOf(0) }
    val report = remember(run) { LensCheck.run(context) }

    // Keep the account's copy up to date, so viewers only offer lenses that exist.
    LaunchedEffect(report) {
        val prefs = Prefs(context)
        val uid = Account.uid
        if (uid != null && prefs.role == Role.CAMERA) {
            runCatching { Devices.saveLenses(uid, prefs.deviceId, report.toLenses()) }
        }
    }

    Column(Modifier.fillMaxSize().background(Color.White)) {
        BlueTopBar("Camera check", onBack = onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(
                "These are the lenses this phone lets apps use. Viewers only show switches for lenses marked Available.",
                fontSize = 15.sp,
                color = SpareColors.TextMuted,
            )
            Surface(
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, SpareColors.Line),
                color = Color.White,
            ) {
                Column {
                    LensRow("Front", "Selfie camera", report.front)
                    HorizontalDivider(color = SpareColors.Line)
                    LensRow("Back", "Main camera", report.back)
                    HorizontalDivider(color = SpareColors.Line)
                    LensRow("Wide angle", report.wideDetail, report.wide)
                    HorizontalDivider(color = SpareColors.Line)
                    LensRow("Microphone", "For live audio and recordings", report.microphone)
                }
            }
            if (report.cameras.isNotEmpty()) {
                Text("Every camera found", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = SpareColors.TextMuted)
                Text(
                    report.cameras.joinToString("\n") { cam ->
                        "Camera ${cam.id} · ${if (cam.front) "front" else "back"} · ${cam.viewDegrees}°" +
                            if (cam.hidden) " · hidden" else ""
                    },
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = SpareColors.Text,
                )
            }
        }
        Column(Modifier.navigationBarsPadding().padding(20.dp)) {
            SecondaryButton("Run check again", onClick = { run++ })
        }
    }
}

@Composable
private fun LensRow(title: String, detail: String, available: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = SpareColors.Text)
            Text(detail, fontSize = 13.sp, color = SpareColors.TextMuted)
        }
        Text(
            if (available) "Available" else "Not available",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (available) SpareColors.GreenText else SpareColors.TextMuted,
            modifier = Modifier
                .background(if (available) Color(0xFFE6F4EA) else SpareColors.Surface, RoundedCornerShape(12.dp))
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}
