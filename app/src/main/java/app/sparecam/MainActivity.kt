package app.sparecam

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.sparecam.data.Account
import app.sparecam.data.Prefs
import app.sparecam.data.Role
import app.sparecam.ui.LoginScreen
import app.sparecam.ui.RoleScreen
import app.sparecam.ui.camera.CameraCheckScreen
import app.sparecam.ui.camera.CameraHomeScreen
import app.sparecam.ui.camera.CameraSetupScreen
import app.sparecam.ui.theme.SpareCamTheme
import app.sparecam.ui.viewer.LiveViewScreen
import app.sparecam.ui.viewer.ViewerShell

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // White status and navigation bars with dark icons, as in the mockup.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.WHITE, Color.WHITE),
            navigationBarStyle = SystemBarStyle.light(Color.WHITE, Color.WHITE),
        )
        setContent {
            SpareCamTheme { AppNavigation() }
        }
    }
}

private object Routes {
    const val LOGIN = "login"
    const val ROLE = "role"
    const val CAMERA_SETUP = "camera/setup"
    const val CAMERA_HOME = "camera/home"
    const val CAMERA_CHECK = "camera/check"
    const val VIEWER = "viewer"
    const val LIVE = "live/{id}"
    fun live(id: String) = "live/$id"
}

/** Where the app should open, given who is logged in and what this phone is. */
private fun homeRoute(prefs: Prefs): String = when {
    !Account.isLoggedIn -> Routes.LOGIN
    prefs.role == Role.VIEWER -> Routes.VIEWER
    prefs.role == Role.CAMERA && prefs.cameraSetupDone -> Routes.CAMERA_HOME
    prefs.role == Role.CAMERA -> Routes.CAMERA_SETUP
    else -> Routes.ROLE
}

/** Go to a screen and clear everything behind it, so Back doesn't return to login. */
private fun NavHostController.resetTo(route: String) {
    navigate(route) {
        popUpTo(graph.id) { inclusive = true }
        launchSingleTop = true
    }
}

@Composable
private fun AppNavigation() {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val nav = rememberNavController()
    val start = remember { homeRoute(prefs) }

    NavHost(navController = nav, startDestination = start) {
        composable(Routes.LOGIN) {
            LoginScreen(onLoggedIn = { nav.resetTo(homeRoute(prefs)) })
        }
        composable(Routes.ROLE) {
            RoleScreen(
                onCamera = { nav.navigate(Routes.CAMERA_SETUP) },
                onViewer = { nav.resetTo(Routes.VIEWER) },
            )
        }
        composable(Routes.CAMERA_SETUP) {
            CameraSetupScreen(
                onDone = { nav.resetTo(Routes.CAMERA_HOME) },
                onLensCheck = { nav.navigate(Routes.CAMERA_CHECK) },
                onBack = {
                    if (!nav.popBackStack()) nav.resetTo(Routes.ROLE)
                },
            )
        }
        composable(Routes.CAMERA_HOME) {
            CameraHomeScreen(
                onLensCheck = { nav.navigate(Routes.CAMERA_CHECK) },
                onFixSetup = { nav.navigate(Routes.CAMERA_SETUP) },
                onRoleCleared = { nav.resetTo(Routes.ROLE) },
                onLoggedOut = { nav.resetTo(Routes.LOGIN) },
            )
        }
        composable(Routes.CAMERA_CHECK) {
            CameraCheckScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.VIEWER) {
            ViewerShell(
                onOpenLive = { id -> nav.navigate(Routes.live(id)) },
                onRoleCleared = { nav.resetTo(Routes.ROLE) },
                onLoggedOut = { nav.resetTo(Routes.LOGIN) },
            )
        }
        composable(Routes.LIVE) { entry ->
            val id = entry.arguments?.getString("id") ?: ""
            LiveViewScreen(
                cameraId = id,
                onBack = { nav.popBackStack() },
                onSwitchCamera = { other ->
                    nav.navigate(Routes.live(other)) {
                        popUpTo(Routes.LIVE) { inclusive = true }
                    }
                },
            )
        }
    }
}
