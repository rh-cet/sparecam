package app.sparecam.drive

import android.content.Context
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope

/**
 * Asks Google for permission to save files to Drive (only files this app
 * creates). The first time, Google shows its account picker and consent
 * screen; after that it answers straight away.
 */
class DriveAuthorizer internal constructor(
    private val context: Context,
    private val launch: (IntentSenderRequest) -> Unit,
) {
    internal var pending: ((String?) -> Unit)? = null

    fun request(onResult: (token: String?) -> Unit) {
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(DRIVE_FILE_SCOPE)))
            .build()
        Identity.getAuthorizationClient(context)
            .authorize(request)
            .addOnSuccessListener { result ->
                val intent = result.pendingIntent
                if (result.hasResolution() && intent != null) {
                    pending = onResult
                    launch(IntentSenderRequest.Builder(intent.intentSender).build())
                } else {
                    onResult(result.accessToken)
                }
            }
            .addOnFailureListener { e ->
                Log.w(TAG, "Drive permission failed", e)
                onResult(null)
            }
    }

    companion object {
        const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"
        private const val TAG = "DriveAuthorizer"
    }
}

@Composable
fun rememberDriveAuthorizer(): DriveAuthorizer {
    val context = LocalContext.current
    var holder: DriveAuthorizer? = null
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val callback = holder?.pending
        holder?.pending = null
        val token = runCatching {
            Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(result.data).accessToken
        }.getOrNull()
        callback?.invoke(token)
    }
    return remember(context) {
        DriveAuthorizer(context) { launcher.launch(it) }
    }.also { holder = it }
}
