package app.stickerdock.android.create

import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.core.view.WindowCompat
import app.stickerdock.ui.ThemeModeState

/**
 * Status and navigation bar icons that follow the app's theme choice, not the phone's dark mode. Without it a
 * creator opened in the app's Light theme on a dark-mode phone showed white icons on the light background, with
 * the system's grey contrast strip behind the navigation buttons (S24 check, 8 Dec).
 */
@Composable
internal fun ComponentActivity.ThemedSystemBars() {
    val dark = ThemeModeState.mode.isDark(isSystemInDarkTheme())
    SideEffect {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
    }
}
