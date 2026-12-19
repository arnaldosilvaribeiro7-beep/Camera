package com.luminacam.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// Nova paleta: Azul-claro, Azul-escuro, Preto e tons frios de alto contraste
val CameraBlack = Color(0xFF000000)
val CameraBgDeep = Color(0xFF060A10)
val CameraSurface = Color(0xFF0D1522)
val CameraSurfaceElevated = Color(0xFF142235)
val CameraSurfaceHighest = Color(0xFF1B2E47)
val CameraBlueDark = Color(0xFF0F2B4C)
val AccentBlue = Color(0xFF64B5F6)
val AccentBlueLight = Color(0xFF90CAF9)
val AccentYellow = Color(0xFFE8D44D) // Reservado pontualmente para o assistente de composição no visor
val OverlayPillDark = Color(0xCC0A1320)
val TextPrimary = Color(0xFFF0F6FC)
val TextSecondary = Color(0xFF96ADC4)

private val LuminaDarkColorScheme = darkColorScheme(
    primary = AccentBlue,
    onPrimary = Color(0xFF061321),
    primaryContainer = CameraBlueDark,
    onPrimaryContainer = AccentBlueLight,
    secondary = AccentBlueLight,
    onSecondary = Color(0xFF061321),
    background = CameraBlack,
    onBackground = TextPrimary,
    surface = CameraSurface,
    onSurface = TextPrimary,
    surfaceVariant = CameraSurfaceElevated,
    onSurfaceVariant = TextSecondary
)

// Formas Material 3 Expressive: cantos suaves e variação sutil de geometria
private val LuminaShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun LuminaCamTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LuminaDarkColorScheme,
        shapes = LuminaShapes,
        content = content
    )
}
