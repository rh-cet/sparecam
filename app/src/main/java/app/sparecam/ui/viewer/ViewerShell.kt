package app.sparecam.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import app.sparecam.ui.theme.SpareColors

private enum class Tab(val label: String, val icon: ImageVector) {
    DEVICES("Devices", Icons.Outlined.Devices),
    RECORDINGS("Recordings", Icons.Outlined.SmartDisplay),
    ME("Me", Icons.Outlined.PersonOutline),
}

/** The viewer's three tabs, as in the homepage mockup. */
@Composable
fun ViewerShell(
    onOpenLive: (cameraId: String) -> Unit,
    onRoleCleared: () -> Unit,
    onLoggedOut: () -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(Tab.DEVICES.ordinal) }
    var recordingsFilter by rememberSaveable { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().background(Color.White)) {
        Box(Modifier.weight(1f)) {
            when (Tab.entries[tab]) {
                Tab.DEVICES -> ViewerHomeScreen(
                    onOpenLive = onOpenLive,
                    onOpenRecordings = { cameraId ->
                        recordingsFilter = cameraId
                        tab = Tab.RECORDINGS.ordinal
                    },
                )
                Tab.RECORDINGS -> RecordingsScreen(
                    cameraFilter = recordingsFilter,
                    onFilterChange = { recordingsFilter = it },
                )
                Tab.ME -> MeScreen(onRoleCleared = onRoleCleared, onLoggedOut = onLoggedOut)
            }
        }
        HorizontalDivider(color = SpareColors.Line)
        NavigationBar(containerColor = Color.White) {
            Tab.entries.forEach { t ->
                NavigationBarItem(
                    selected = tab == t.ordinal,
                    onClick = {
                        if (t == Tab.RECORDINGS) recordingsFilter = null
                        tab = t.ordinal
                    },
                    icon = { Icon(t.icon, contentDescription = null) },
                    label = { Text(t.label) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = SpareColors.Blue,
                        selectedTextColor = SpareColors.Blue,
                        indicatorColor = Color(0xFFEAF4FB),
                        unselectedIconColor = SpareColors.TextMuted,
                        unselectedTextColor = SpareColors.TextMuted,
                    ),
                )
            }
        }
    }
}

