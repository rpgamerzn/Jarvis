package com.jarvis.assistant.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val JarvisBg = Color(0xFF050A12)
val JarvisBgDeep = Color(0xFF02060B)
val JarvisPanel = Color(0xFF0B1622)
val JarvisPanelHi = Color(0xFF102132)
val JarvisCyan = Color(0xFF4DE8FF)
val JarvisBlue = Color(0xFF1E90FF)
val JarvisGreen = Color(0xFF6CFFC8)
val JarvisAmber = Color(0xFFFFC857)
val JarvisText = Color(0xFFE8F8FF)
val JarvisMuted = Color(0xFF7E96AA)
val JarvisLine = Color(0xFF1B3246)

private val JarvisColors = darkColorScheme(
    primary = JarvisCyan,
    onPrimary = Color(0xFF00232B),
    secondary = JarvisBlue,
    onSecondary = Color.White,
    background = JarvisBg,
    onBackground = JarvisText,
    surface = JarvisPanel,
    onSurface = JarvisText,
    surfaceVariant = JarvisPanelHi,
    onSurfaceVariant = JarvisMuted,
    outline = JarvisLine,
    error = Color(0xFFFF6B6B)
)

@Composable
fun JarvisTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = JarvisColors,
        typography = MaterialTheme.typography.copy(
            titleLarge = TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
                letterSpacing = 1.sp
            ),
            bodyLarge = TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Normal,
                fontSize = 15.sp,
                lineHeight = 21.sp
            ),
            bodyMedium = TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Normal,
                fontSize = 13.sp,
                lineHeight = 19.sp
            ),
            labelSmall = TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Medium,
                fontSize = 9.sp,
                letterSpacing = 1.5.sp
            )
        ),
        content = content
    )
}
