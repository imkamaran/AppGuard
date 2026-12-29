package io.github.imkamaran.appguard.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import io.github.imkamaran.appguard.policy.ThemeMode
import io.github.imkamaran.appguard.policy.UiSettings

private val Light = lightColorScheme(
    primary = Color(0xFF1B6B55),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFA6F2D6),
    onPrimaryContainer = Color(0xFF002118),
    secondary = Color(0xFF4C6359),
    secondaryContainer = Color(0xFFCEE9DB),
    onSecondaryContainer = Color(0xFF082018),
    tertiary = Color(0xFF3E6374),
    tertiaryContainer = Color(0xFFC2E8FC),
    onTertiaryContainer = Color(0xFF001F2A),
    error = Color(0xFFBA1A1A),
    background = Color(0xFFF5FBF6),
    surface = Color(0xFFF5FBF6),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFB7C5FF),
    onPrimary = Color(0xFF172D61),
    primaryContainer = Color(0xFF304578),
    onPrimaryContainer = Color(0xFFDCE2FF),
    secondary = Color(0xFFC1C6DD),
    secondaryContainer = Color(0xFF3F465C),
    onSecondaryContainer = Color(0xFFE0E5FC),
    tertiary = Color(0xFFDEBCE6),
    tertiaryContainer = Color(0xFF563C62),
    onTertiaryContainer = Color(0xFFFAD8FF),
    error = Color(0xFFFFB4AB),
    background = Color(0xFF11131C),
    surface = Color(0xFF11131C),
    surfaceContainerLow = Color(0xFF191C29),
    surfaceContainer = Color(0xFF1F2332),
    surfaceContainerHigh = Color(0xFF292E40),
    surfaceContainerHighest = Color(0xFF34394B),
)

/** Whether the app should currently render dark, given the user's choice. */
@Composable
fun isAppInDarkTheme(ui: UiSettings): Boolean = when (ui.theme) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun AppGuardTheme(ui: UiSettings, content: @Composable () -> Unit) {
    val dark = isAppInDarkTheme(ui)
    val scheme = when {
        ui.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val ctx = LocalContext.current
            if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        }
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
