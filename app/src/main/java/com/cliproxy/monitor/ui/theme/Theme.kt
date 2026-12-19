package com.cliproxy.monitor.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF0F5C99),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD3E4FF),
    onPrimaryContainer = Color(0xFF001C38),
    secondary = Color(0xFF4F5F73),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD2E4FB),
    onSecondaryContainer = Color(0xFF0B1C2D),
    background = Color(0xFFF8F9FC),
    onBackground = Color(0xFF191C20),
    surface = Color(0xFFF8F9FC),
    onSurface = Color(0xFF191C20),
    surfaceVariant = Color(0xFFDFE3EB),
    onSurfaceVariant = Color(0xFF43474E),
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF9ADBCB),
    onPrimary = Color(0xFF00382F),
    primaryContainer = Color(0xFF173F39),
    onPrimaryContainer = Color(0xFFB6F2E2),
    secondary = Color(0xFFB6CCC5),
    onSecondary = Color(0xFF20332E),
    secondaryContainer = Color(0xFF334A44),
    onSecondaryContainer = Color(0xFFD2E9E1),
    background = Color(0xFF101613),
    onBackground = Color(0xFFE3EAE5),
    surface = Color(0xFF171E1B),
    onSurface = Color(0xFFE3EAE5),
    surfaceVariant = Color(0xFF252F2B),
    onSurfaceVariant = Color(0xFFB8C8C1),
    outline = Color(0xFF53645D),
    outlineVariant = Color(0xFF35423C),
)

/**
 * Material 3 theme for CLIProxy Monitor.
 */
@Composable
fun CLIProxyMonitorTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        typography = Typography(),
        shapes = Shapes(
            extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
            small = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
            medium = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
            large = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
            extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
        ),
        content = content,
    )
}
