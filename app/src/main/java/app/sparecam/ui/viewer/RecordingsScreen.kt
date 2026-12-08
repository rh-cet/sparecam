package app.sparecam.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sparecam.ui.BlueTopBar
import app.sparecam.ui.theme.SpareColors

/** Filled in during Phase 4, when recording and Google Drive arrive. */
@Composable
fun RecordingsScreen() {
    Column(Modifier.fillMaxSize().background(Color.White)) {
        BlueTopBar("Recordings")
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            Icon(Icons.Outlined.SmartDisplay, contentDescription = null, tint = SpareColors.TextMuted, modifier = Modifier.size(48.dp))
            Text("No recordings yet", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = SpareColors.Text)
            Text(
                "Recording from the live view, saved to your Google Drive, comes in a later update.",
                fontSize = 14.sp,
                color = SpareColors.TextMuted,
                textAlign = TextAlign.Center,
            )
        }
    }
}
