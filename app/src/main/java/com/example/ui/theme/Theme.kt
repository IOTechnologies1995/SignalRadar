package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = SignalEmerald,
    onPrimary = OnSignalEmerald,
    primaryContainer = SignalEmeraldContainer,
    onPrimaryContainer = OnSignalEmeraldContainer,
    secondary = RadarCyan,
    onSecondary = OnRadarCyan,
    secondaryContainer = RadarCyanContainer,
    onSecondaryContainer = OnRadarCyanContainer,
    tertiary = CellularAmber,
    onTertiary = OnCellularAmber,
    tertiaryContainer = CellularAmberContainer,
    onTertiaryContainer = OnCellularAmberContainer,
    error = SignalCoral,
    onError = OnSignalCoral,
    errorContainer = SignalCoralContainer,
    onErrorContainer = OnSignalCoralContainer,
    background = ObsidianBackground,
    onBackground = TextPrimaryDark,
    surface = ObsidianSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = ObsidianSurfaceVariant,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLowest = ObsidianBackground,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceVariant,
    surfaceContainerHigh = ObsidianSurfaceElevated,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineVariant,
)

private val LightColorScheme = lightColorScheme(
    primary = EmeraldLight,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCFFCE8),
    onPrimaryContainer = Color(0xFF00291B),
    secondary = CyanLight,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD1F4FF),
    onSecondaryContainer = Color(0xFF002733),
    tertiary = AmberLight,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFEF0C7),
    onTertiaryContainer = Color(0xFF331C00),
    error = CoralLight,
    onError = Color.White,
    background = DaylightBackground,
    onBackground = TextPrimaryLight,
    surface = DaylightSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = DaylightSurfaceVariant,
    onSurfaceVariant = TextSecondaryLight,
    outline = DaylightOutline,
    outlineVariant = Color(0xFFD8E1EC),
)

@Immutable
data class SignalSemanticColors(
    val wifi: Color,
    val cellular: Color,
    val bluetooth: Color,
    val excellent: Color,
    val good: Color,
    val fair: Color,
    val poor: Color,
    val radarField: Color,
    val radarRing: Color,
)

val LocalSignalColors = staticCompositionLocalOf {
    SignalSemanticColors(
        wifi = RadarCyan,
        cellular = CellularAmber,
        bluetooth = BluetoothViolet,
        excellent = SignalEmerald,
        good = RadarCyan,
        fair = CellularAmber,
        poor = SignalCoral,
        radarField = Color(0xFF060B12),
        radarRing = Color(0xFF1A3346),
    )
}

val SignalRadarShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
)

@Composable
fun SignalRadarTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val semanticColors = if (darkTheme) {
        SignalSemanticColors(
            wifi = RadarCyan,
            cellular = CellularAmber,
            bluetooth = BluetoothViolet,
            excellent = SignalEmerald,
            good = RadarCyan,
            fair = CellularAmber,
            poor = SignalCoral,
            radarField = Color(0xFF050A11),
            radarRing = Color(0xFF1A3447),
        )
    } else {
        SignalSemanticColors(
            wifi = CyanLight,
            cellular = AmberLight,
            bluetooth = BluetoothLight,
            excellent = EmeraldLight,
            good = CyanLight,
            fair = AmberLight,
            poor = CoralLight,
            radarField = Color(0xFF0B1623),
            radarRing = Color(0xFF214056),
        )
    }

    androidx.compose.runtime.CompositionLocalProvider(
        LocalSignalColors provides semanticColors
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SignalRadarTypography,
            shapes = SignalRadarShapes,
            content = content,
        )
    }
}
