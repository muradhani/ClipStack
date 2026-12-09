package com.example.clipstack.common.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.WindowCompat

/**
 * Extended palette accessible via LocalClipStackColors.
 */
data class ClipStackColors(
    val bg: Color,
    val s1: Color,
    val s2: Color,
    val s3: Color,
    val tx: Color,
    val mu: Color,
    val border: Color,
    val violet: Color = Violet,
    val cyan: Color = Cyan,
    val green: Color = Green,
    val amber: Color = Amber,
    val isDark: Boolean
)

val LocalClipStackColors = compositionLocalOf {
    ClipStackColors(
        bg = DarkBg, s1 = DarkS1, s2 = DarkS2, s3 = DarkS3,
        tx = DarkText, mu = DarkMuted, border = DarkBorder, isDark = true
    )
}

private val DarkColorScheme = darkColorScheme(
    primary = Violet,
    secondary = Cyan,
    tertiary = Green,
    background = DarkBg,
    surface = DarkS1,
    surfaceVariant = DarkS2,
    onPrimary = Color.White,
    onSecondary = Color.Black,
    onTertiary = Color.White,
    onBackground = DarkText,
    onSurface = DarkText,
    outline = DarkBorder
)

private val LightColorScheme = lightColorScheme(
    primary = Violet,
    secondary = Cyan,
    tertiary = Green,
    background = LightBg,
    surface = LightS1,
    surfaceVariant = LightS2,
    onPrimary = Color.White,
    onSecondary = Color.Black,
    onTertiary = Color.White,
    onBackground = LightText,
    onSurface = LightText,
    outline = LightBorder
)

@Composable
fun ClipStackTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val clipStackColors = if (darkTheme) {
        ClipStackColors(
            bg = DarkBg, s1 = DarkS1, s2 = DarkS2, s3 = DarkS3,
            tx = DarkText, mu = DarkMuted, border = DarkBorder, isDark = true
        )
    } else {
        ClipStackColors(
            bg = LightBg, s1 = LightS1, s2 = LightS2, s3 = LightS3,
            tx = LightText, mu = LightMuted, border = LightBorder, isDark = false
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.navigationBarColor = Color.Transparent.toArgb()
            window.isNavigationBarContrastEnforced = false
            WindowCompat.setDecorFitsSystemWindows(window, false)
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    CompositionLocalProvider(LocalClipStackColors provides clipStackColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
