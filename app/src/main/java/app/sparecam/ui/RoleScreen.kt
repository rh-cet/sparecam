package app.sparecam.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sparecam.data.Account
import app.sparecam.data.Role
import app.sparecam.data.Session
import app.sparecam.ui.theme.SpareColors
import kotlinx.coroutines.launch

@Composable
fun RoleScreen(onCamera: () -> Unit, onViewer: () -> Unit) {
    var choice by remember { mutableStateOf(Role.CAMERA) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    Column(
        Modifier
            .fillMaxSize()
            .background(Color.White)
            .systemBarsPadding()
            .padding(horizontal = 24.dp, vertical = 40.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Logged in as ${Account.username ?: ""}", fontSize = 13.sp, color = SpareColors.TextMuted)
            Text(
                "How will this phone be used?",
                fontSize = 28.sp,
                lineHeight = 34.sp,
                fontWeight = FontWeight.SemiBold,
                color = SpareColors.Text,
            )
        }
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            RoleCard(
                icon = Icons.Filled.Videocam,
                title = "Camera",
                body = "Point this phone at what you want to watch. It waits in standby, with the camera off, until a viewer opens it.",
                selected = choice == Role.CAMERA,
                onSelect = { choice = Role.CAMERA },
            )
            RoleCard(
                icon = Icons.Filled.PhoneAndroid,
                title = "Viewer",
                body = "Watch and listen to your cameras from anywhere, switch lenses and record to Google Drive.",
                selected = choice == Role.VIEWER,
                onSelect = { choice = Role.VIEWER },
            )
        }
        Spacer(Modifier.weight(1f))
        Text(
            "A phone has one role at a time. You can change it later.",
            fontSize = 13.sp,
            color = SpareColors.TextMuted,
            modifier = Modifier.fillMaxWidth(),
        )
        error?.let { Text(it, color = SpareColors.Red, fontSize = 14.sp) }
        PrimaryButton(
            text = if (choice == Role.CAMERA) "Continue as Camera" else "Continue as Viewer",
            busy = busy,
            onClick = {
                if (choice == Role.CAMERA) {
                    // The camera is registered at the end of its setup, once it has a name.
                    onCamera()
                } else {
                    busy = true
                    scope.launch {
                        val result = runCatching { Session.becomeViewer(context) }
                        busy = false
                        if (result.isSuccess) onViewer()
                        else error = "Couldn't save this phone's role. Check the connection and try again."
                    }
                }
            },
        )
    }
}

@Composable
private fun RoleCard(
    icon: ImageVector,
    title: String,
    body: String,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) Color(0xFFEAF4FB) else Color.White,
        border = BorderStroke(2.dp, if (selected) SpareColors.Blue else SpareColors.Line),
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onSelect, role = SemanticRole.RadioButton),
    ) {
        Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(
                Modifier.size(48.dp).background(if (selected) SpareColors.Blue else SpareColors.Surface, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = if (selected) Color.White else SpareColors.Text)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = SpareColors.Text)
                Text(body, fontSize = 14.sp, lineHeight = 21.sp, color = SpareColors.TextMuted)
            }
            RadioButton(
                selected = selected,
                onClick = null,
                colors = RadioButtonDefaults.colors(selectedColor = SpareColors.Blue),
            )
        }
    }
}
