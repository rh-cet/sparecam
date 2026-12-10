package app.sparecam.ui.viewer

import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sparecam.data.Account
import app.sparecam.drive.Recording
import app.sparecam.drive.RecordingStatus
import app.sparecam.drive.Recordings
import app.sparecam.ui.BlueTopBar
import app.sparecam.ui.theme.SpareColors
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emptyFlow

/** Recordings saved by the cameras; each opens in Google Drive. */
@Composable
fun RecordingsScreen(cameraFilter: String?, onFilterChange: (String?) -> Unit) {
    val context = LocalContext.current
    val uid = Account.uid
    val flow = remember(uid) {
        if (uid == null) emptyFlow<List<Recording>>() else Recordings.all(uid).catch { emit(emptyList()) }
    }
    val recordings by flow.collectAsState(initial = null)

    Column(Modifier.fillMaxSize().background(Color.White)) {
        BlueTopBar("Recordings")
        val list = recordings
        if (list == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = SpareColors.Blue)
            }
            return@Column
        }

        // Filter chips: All, then one per camera that has recordings.
        val cameras = list.map { it.cameraId to it.cameraName }.distinctBy { it.first }
        if (cameras.size > 1 || cameraFilter != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = cameraFilter == null,
                    onClick = { onFilterChange(null) },
                    label = { Text("All") },
                    colors = chipColors(),
                )
                cameras.forEach { (id, name) ->
                    FilterChip(
                        selected = cameraFilter == id,
                        onClick = { onFilterChange(id) },
                        label = { Text(name) },
                        colors = chipColors(),
                    )
                }
            }
        }

        val shown = if (cameraFilter == null) list else list.filter { it.cameraId == cameraFilter }
        if (shown.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            ) {
                Icon(Icons.Outlined.SmartDisplay, contentDescription = null, tint = SpareColors.TextMuted, modifier = Modifier.size(48.dp))
                Text("No recordings yet", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = SpareColors.Text)
                Text(
                    "Open a camera and press Record. Recordings are saved to Google Drive › ZpareCam.",
                    fontSize = 14.sp,
                    color = SpareColors.TextMuted,
                    textAlign = TextAlign.Center,
                )
            }
            return@Column
        }

        LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
            items(shown, key = { it.id }) { rec ->
                RecordingRow(rec) {
                    rec.link?.let { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) }
                }
                HorizontalDivider(color = SpareColors.Line)
            }
        }
    }
}

@Composable
private fun chipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = Color(0xFFEAF4FB),
    selectedLabelColor = SpareColors.Blue,
)

@Composable
private fun RecordingRow(rec: Recording, onOpen: () -> Unit) {
    val context = LocalContext.current
    val saved = rec.status == RecordingStatus.SAVED && rec.link != null
    val (statusText, statusColor) = when (rec.status) {
        RecordingStatus.SAVED -> "Saved to Drive" to SpareColors.GreenText
        RecordingStatus.WAITING_FOR_DRIVE -> "Waiting for Drive access · open a camera to refresh it" to SpareColors.Amber
        RecordingStatus.FAILED -> "Upload failed · it will retry" to SpareColors.Red
        else -> "Uploading from the camera…" to SpareColors.Amber
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = saved, onClick = onOpen)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                rec.cameraName + " · " + DateUtils.formatDateTime(
                    context, rec.startedAt,
                    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
                ),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = SpareColors.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                DateUtils.formatElapsedTime(rec.durationMs / 1000) + " · " + Formatter.formatShortFileSize(context, rec.sizeBytes),
                fontSize = 13.sp,
                color = SpareColors.TextMuted,
            )
            Text(statusText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = statusColor)
        }
        if (saved) {
            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Open in Google Drive", tint = SpareColors.Blue)
        }
    }
}
