package cn.yitang.tripbook.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val LightColors = lightColorScheme(
    primary = Blue700,
    onPrimary = androidx.compose.ui.graphics.Color.White,
    primaryContainer = Blue50,
    onPrimaryContainer = Blue900,
    secondary = Blue500,
    onSecondary = androidx.compose.ui.graphics.Color.White,
    background = PageBackground,
    onBackground = Ink,
    surface = androidx.compose.ui.graphics.Color.White,
    onSurface = Ink,
    surfaceVariant = Blue50,
    onSurfaceVariant = InkMuted,
    outline = Divider,
    error = Red700
)

private val DarkColors = darkColorScheme(
    primary = Blue500,
    onPrimary = androidx.compose.ui.graphics.Color.Black,
    primaryContainer = Blue900,
    onPrimaryContainer = androidx.compose.ui.graphics.Color.White,
    secondary = Blue500,
    background = DarkBackground,
    onBackground = androidx.compose.ui.graphics.Color(0xFFECEDEF),
    surface = DarkSurface,
    onSurface = androidx.compose.ui.graphics.Color(0xFFECEDEF),
    surfaceVariant = androidx.compose.ui.graphics.Color(0xFF262C33),
    onSurfaceVariant = androidx.compose.ui.graphics.Color(0xFFB6BCC4),
    outline = DarkDivider,
    error = androidx.compose.ui.graphics.Color(0xFFEF9A9A)
)

@Composable
fun YiTangTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = YiTangTypography,
        content = content
    )
}