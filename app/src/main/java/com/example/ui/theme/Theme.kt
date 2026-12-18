package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.data.model.ThemePreference

@Immutable
data class VortexExtraColors(
    val success: Color,
    val warning: Color,
    val accentIndigo: Color,
    val terminalBg: Color
)

val LocalVortexColors = staticCompositionLocalOf {
    VortexExtraColors(
        success = VortexEmeraldDark,
        warning = VortexAmberDark,
        accentIndigo = VortexIndigoDark,
        terminalBg = Color(0xFF070A10)
    )
}

private val VortexDarkColorScheme = darkColorScheme(
    primary = VortexCyanDark,
    onPrimary = VortexOnCyanDark,
    primaryContainer = VortexCyanContainerDark,
    onPrimaryContainer = VortexOnCyanContainerDark,
    secondary = VortexEmeraldDark,
    onSecondary = VortexOnEmeraldDark,
    secondaryContainer = VortexEmeraldContainerDark,
    onSecondaryContainer = VortexOnEmeraldContainerDark,
    tertiary = VortexIndigoDark,
    background = VortexVoidDark,
    onBackground = VortexTextPrimaryDark,
    surface = VortexSurfaceDark,
    onSurface = VortexTextPrimaryDark,
    surfaceVariant = VortexSurfaceElevatedDark,
    onSurfaceVariant = VortexTextSecondaryDark,
    surfaceContainerLowest = VortexVoidDark,
    surfaceContainerLow = VortexSurfaceDark,
    surfaceContainer = VortexSurfaceElevatedDark,
    surfaceContainerHigh = VortexSurfaceHighestDark,
    outline = VortexOutlineDark,
    outlineVariant = Color(0xFF1F2B3F),
    error = VortexErrorDark,
    errorContainer = VortexErrorContainerDark,
    onErrorContainer = VortexOnErrorContainerDark
)

private val VortexLightColorScheme = lightColorScheme(
    primary = VortexCyanLight,
    onPrimary = VortexOnCyanLight,
    primaryContainer = VortexCyanContainerLight,
    onPrimaryContainer = VortexOnCyanContainerLight,
    secondary = VortexEmeraldLight,
    onSecondary = VortexOnEmeraldLight,
    secondaryContainer = VortexEmeraldContainerLight,
    onSecondaryContainer = VortexOnEmeraldContainerLight,
    tertiary = VortexIndigoLight,
    background = VortexCanvasLight,
    onBackground = VortexTextPrimaryLight,
    surface = VortexSurfaceLight,
    onSurface = VortexTextPrimaryLight,
    surfaceVariant = VortexSurfaceElevatedLight,
    onSurfaceVariant = VortexTextSecondaryLight,
    surfaceContainerLowest = VortexSurfaceLight,
    surfaceContainerLow = VortexCanvasLight,
    surfaceContainer = VortexSurfaceElevatedLight,
    surfaceContainerHigh = VortexSurfaceHighestLight,
    outline = VortexOutlineLight,
    outlineVariant = Color(0xFFD5E1EE),
    error = VortexErrorLight,
    errorContainer = VortexErrorContainerLight,
    onErrorContainer = VortexOnErrorContainerLight
)

val VortexShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun VortexTheme(
    themePreference: ThemePreference = ThemePreference.DARK,
    content: @Composable () -> Unit
) {
    val isDark = when (themePreference) {
        ThemePreference.DARK -> true
        ThemePreference.LIGHT -> false
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
    }

    val colorScheme = if (isDark) VortexDarkColorScheme else VortexLightColorScheme
    val extraColors = if (isDark) {
        VortexExtraColors(
            success = VortexEmeraldDark,
            warning = VortexAmberDark,
            accentIndigo = VortexIndigoDark,
            terminalBg = Color(0xFF070A10)
        )
    } else {
        VortexExtraColors(
            success = VortexEmeraldLight,
            warning = VortexAmberLight,
            accentIndigo = VortexIndigoLight,
            terminalBg = Color(0xFF0F172A)
        )
    }

    CompositionLocalProvider(LocalVortexColors provides extraColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = VortexShapes,
            content = content
        )
    }
}
