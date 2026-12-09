package cn.yitang.tripbook.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/** 大字模式的放大倍数。1.2 会让部分两行文字的行高被撑破，1.15 是试出来的安全值 */
private const val LARGE_TEXT_SCALE = 1.15f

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
    error = Red700,
    /*
     * 弹出层（对话框、菜单、底部弹层）默认用的是 surfaceContainer* 这一组。
     * M3 的默认值是带一点紫调的中性色，跟这里的蓝灰配色不是一家人——
     * 不写的话，设置页的弹窗会突然变成淡紫，和旁边白底的分段弹窗完全是两个 App。
     * 全部压成纯白，层次交给阴影和蒙层。
     */
    surfaceContainerLowest = androidx.compose.ui.graphics.Color.White,
    surfaceContainerLow = androidx.compose.ui.graphics.Color.White,
    surfaceContainer = androidx.compose.ui.graphics.Color.White,
    surfaceContainerHigh = androidx.compose.ui.graphics.Color.White,
    surfaceContainerHighest = androidx.compose.ui.graphics.Color.White,
    surfaceDim = PageBackground,
    surfaceBright = androidx.compose.ui.graphics.Color.White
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
    error = androidx.compose.ui.graphics.Color(0xFFEF9A9A),
    // 同上：夜间也要压成 DarkSurface，否则弹窗会比页面泛一点紫
    surfaceContainerLowest = DarkSurface,
    surfaceContainerLow = DarkSurface,
    surfaceContainer = DarkSurface,
    surfaceContainerHigh = DarkSurface,
    surfaceContainerHighest = DarkSurface,
    surfaceDim = DarkBackground,
    surfaceBright = DarkSurface
)

/**
 * 全局主题。
 *
 * 【大字模式为什么改 fontScale 而不是逐个改 sp】
 * 全项目几十处字体都是 `titleMedium` 这种语义样式，字号藏在 Typography 里。
 * 要是挨处放大，一是漏，二是以后新增文字又得记得放大一次。
 * 这里把系统的 fontScale 乘上去，所有 sp 一次性变大，
 * 而 dp（间距、圆角、点击区）完全不动——布局不会被撑变形，只是字更大了。
 */
@Composable
fun YiTangTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    largeText: Boolean = false,
    content: @Composable () -> Unit
) {
    val base = LocalDensity.current
    val density = if (largeText) {
        Density(density = base.density, fontScale = base.fontScale * LARGE_TEXT_SCALE)
    } else {
        base
    }

    CompositionLocalProvider(LocalDensity provides density) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = YiTangTypography,
            content = content
        )
    }
}