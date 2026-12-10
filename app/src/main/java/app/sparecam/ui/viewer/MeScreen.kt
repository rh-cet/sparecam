package app.sparecam.ui.viewer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sparecam.BuildConfig
import app.sparecam.data.Account
import app.sparecam.data.Session
import app.sparecam.drive.DriveAccess
import app.sparecam.drive.rememberDriveAuthorizer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import app.sparecam.ui.BlueTopBar
import app.sparecam.ui.SectionLabel
import app.sparecam.ui.theme.SpareColors
import kotlinx.coroutines.launch

@Composable
fun MeScreen(onRoleCleared: () -> Unit, onLoggedOut: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val authorizer = rememberDriveAuthorizer()
    var driveError by remember { mutableStateOf<String?>(null) }
    val uid = Account.uid
    val driveFlow = remember(uid) { if (uid == null) emptyFlow<Boolean>() else DriveAccess.connected(uid) }
    val driveConnected by driveFlow.collectAsState(initial = false)

    Column(Modifier.fillMaxSize().background(Color.White)) {
        BlueTopBar("Me")
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel("Account")
                Card {
                    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Logged in as", fontSize = 15.sp, color = SpareColors.Text)
                        Text(Account.username ?: "", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = SpareColors.Text)
                    }
                    HorizontalDivider(color = SpareColors.Line)
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("This phone is a Viewer", fontSize = 15.sp, color = SpareColors.Text)
                        TextButton(onClick = { scope.launch { Session.changeRole(context); onRoleCleared() } }) {
                            Text("Change role", color = SpareColors.Blue, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel("Google Drive")
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            if (driveConnected) "Connected" else "Not connected",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (driveConnected) SpareColors.GreenText else SpareColors.Text,
                        )
                        Text(
                            "Recordings are saved to Drive › ZpareCam, with a folder for each camera. The app can only see the files it creates.",
                            fontSize = 13.sp,
                            color = SpareColors.TextMuted,
                        )
                        driveError?.let { Text(it, fontSize = 13.sp, color = SpareColors.Red) }
                        if (driveConnected) {
                            OutlinedButton(
                                onClick = {
                                    val id = Account.uid ?: return@OutlinedButton
                                    scope.launch { runCatching { DriveAccess.disconnect(id) } }
                                },
                                shape = RoundedCornerShape(10.dp),
                            ) { Text("Disconnect", color = SpareColors.Text) }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    driveError = null
                                    authorizer.request { token ->
                                        val id = Account.uid
                                        if (token == null || id == null) {
                                            driveError = "Google Drive wasn't connected. Try again."
                                        } else {
                                            scope.launch { runCatching { DriveAccess.saveToken(id, token) } }
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                            ) { Text("Connect Google Drive", color = SpareColors.Blue, fontWeight = FontWeight.SemiBold) }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("ZpareCam ${BuildConfig.VERSION_NAME}", fontSize = 12.sp, color = SpareColors.TextMuted)
                TextButton(onClick = { scope.launch { Session.logOut(context); onLoggedOut() } }) {
                    Text("Log out", color = SpareColors.Red, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, SpareColors.Line),
        color = Color.White,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column { content() }
    }
}
