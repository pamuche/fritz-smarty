package de.smarty.fritz.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val Dark = darkColorScheme(primary = Color(0xFFFFB68A), secondary = Color(0xFF8ECDFF))
private val Light = lightColorScheme(primary = Color(0xFFB4541E), secondary = Color(0xFF00658F))

@Composable
fun SmartyTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> Dark
        else -> Light
    }
    val base = Typography()
    MaterialTheme(
        colorScheme = scheme,
        typography = base.copy(
            displayLarge = base.displayLarge.copy(fontWeight = FontWeight.Light, fontSize = 64.sp),
            headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        ),
        content = content,
    )
}

/** Cold blue → warm orange, by target/measured temperature (°C). */
fun heatColor(celsius: Float?): Color {
    if (celsius == null) return Color(0xFF8A8F98)
    val t = ((celsius - 12f) / 14f).coerceIn(0f, 1f)
    return if (t < 0.5f) lerp(Color(0xFF4A90E2), Color(0xFFF5A623), t * 2)
    else lerp(Color(0xFFF5A623), Color(0xFFE2553B), (t - 0.5f) * 2)
}
