package com.multiboom.studio.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val BoomPink = Color(0xFFFF4FA3)
val BoomYellow = Color(0xFFFFD23F)
val BoomViolet = Color(0xFF7C4DFF)
val BoomCyan = Color(0xFF34D6E8)
val BoomGreen = Color(0xFF3DDC97)
val BoomRed = Color(0xFFFF5D6C)

val BoomGradient = Brush.linearGradient(listOf(BoomViolet, BoomPink, BoomYellow))

private val Dark = darkColorScheme(
    primary = BoomPink, onPrimary = Color.White,
    secondary = BoomYellow, onSecondary = Color(0xFF231A00),
    tertiary = BoomCyan,
    background = Color(0xFF0E0B16), onBackground = Color(0xFFEDE7FA),
    surface = Color(0xFF17121F), onSurface = Color(0xFFEDE7FA),
    surfaceVariant = Color(0xFF241D30), onSurfaceVariant = Color(0xFFBDB3CE),
    surfaceContainer = Color(0xFF1C1626),
    outline = Color(0xFF4A3F5C), error = BoomRed,
)

private val Light = lightColorScheme(
    primary = Color(0xFFD81B7A), onPrimary = Color.White,
    secondary = Color(0xFFB88600), tertiary = Color(0xFF00838F),
    background = Color(0xFFFBF8FF), surface = Color.White,
    surfaceVariant = Color(0xFFF1EAF8), onSurfaceVariant = Color(0xFF51475F),
    surfaceContainer = Color(0xFFF5F0FA), error = Color(0xFFC62828),
)

private val Type = Typography(
    headlineMedium = TextStyle(fontWeight = FontWeight.ExtraBold, fontSize = 26.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 20.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
)

@Composable
fun MultiBoomTheme(dark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) Dark else Light, typography = Type, content = content)
}
