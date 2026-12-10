package com.yuanbao.reader.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 纸感设计体系 v2。
 * 双色阶独立调色（不是简单反色）、衬线标题 + 无衬线正文、圆角与留白令牌化。
 * 参考公开设计系统「扩展色板 + Motion 令牌」的组织方式，数值与命名全部独立设定。
 */
object Paper {
    val Paper = Color(0xFFFAF6F2)
    val PaperElevated = Color(0xFFF3ECE5)
    val PaperDark = Color(0xFF161412)
    val PaperDarkElevated = Color(0xFF221F1C)
    val Ink = Color(0xFF2B2622)
    val InkSoft = Color(0xFF5C524A)
    val InkDark = Color(0xFFEDE6DF)
    val InkDarkSoft = Color(0xFFB9AEA3)
    val Accent = Color(0xFF8C5B3F)
    val AccentSoft = Color(0xFFC79A78)
    val AccentDark = Color(0xFFD9A57E)
    val Seal = Color(0xFF9C3D33)
    val Sepia = Color(0xFFF3E7CE)
    val Green = Color(0xFFE3EFE0)
    val Night = Color(0xFF111418)
    val Subtle = Color(0xFF9C8F84)
    val SubtleDark = Color(0xFF7C736B)
    val Line = Color(0xFFE7DED6)
    val LineDark = Color(0xFF2E2A27)
    val Wood = Color(0xFFD9C3B0)
    val WoodDeep = Color(0xFF8C6A55)

    fun background(name: String, dark: Boolean): Color = when {
        dark -> if (name == "night" || name == "ink") Night else PaperDark
        name == "sepia" -> Sepia
        name == "green" -> Green
        name == "mist" -> Color(0xFFE8EEF6)
        name == "night" -> Night
        name == "ink" -> Color(0xFF0B0B0C)
        else -> Paper
    }
    fun foreground(name: String, dark: Boolean): Color = when {
        dark || name == "night" || name == "ink" -> InkDark
        else -> Ink
    }
}

object ShapeTokens {
    val Small = RoundedCornerShape(8.dp)
    val Medium = RoundedCornerShape(14.dp)
    val Large = RoundedCornerShape(22.dp)
    val Cover = RoundedCornerShape(10.dp)
    val Sheet = RoundedCornerShape(28.dp)
}

private val Light = lightColorScheme(
    primary = Paper.Accent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF1E2D6),
    onPrimaryContainer = Paper.Ink,
    secondary = Color(0xFF6E7C6B),
    onSecondary = Color.White,
    tertiary = Paper.Seal,
    background = Paper.Paper,
    onBackground = Paper.Ink,
    surface = Paper.Paper,
    onSurface = Paper.Ink,
    surfaceVariant = Paper.PaperElevated,
    onSurfaceVariant = Paper.InkSoft,
    surfaceContainerHigh = Color(0xFFEFE7DF),
    outline = Paper.Line,
    outlineVariant = Color(0xFFD8CFC6),
    error = Paper.Seal
)

private val Dark = darkColorScheme(
    primary = Paper.AccentDark,
    onPrimary = Paper.PaperDark,
    primaryContainer = Color(0xFF493324),
    onPrimaryContainer = Paper.InkDark,
    secondary = Color(0xFF9DB09A),
    onSecondary = Paper.PaperDark,
    tertiary = Color(0xFFD98C7E),
    background = Paper.PaperDark,
    onBackground = Paper.InkDark,
    surface = Paper.PaperDark,
    onSurface = Paper.InkDark,
    surfaceVariant = Paper.PaperDarkElevated,
    onSurfaceVariant = Paper.InkDarkSoft,
    surfaceContainerHigh = Color(0xFF2C2824),
    outline = Paper.LineDark,
    outlineVariant = Color(0xFF3C3732),
    error = Color(0xFFE08C82)
)

private val Type = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold,
        fontSize = 34.sp, letterSpacing = 2.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp, letterSpacing = 1.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp, letterSpacing = 0.6.sp
    ),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 17.sp),
    titleSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 14.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 26.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 22.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 19.sp),
    labelMedium = TextStyle(fontSize = 12.sp, letterSpacing = 0.8.sp),
    labelSmall = TextStyle(fontSize = 11.sp, letterSpacing = 0.6.sp)
)

@Composable
fun PerfectReaderTheme(
    dark: Boolean = isSystemInDarkTheme(),
    themeId: String = "paper",
    highContrast: Boolean = false,
    content: @Composable () -> Unit
) {
    val pack = ThemeStore.of(themeId)
    val effectiveDark = dark || pack.dark
    val base = if (effectiveDark) Dark else Light
    val scheme = base.copy(
        primary = pack.primary,
        onPrimary = if (effectiveDark) Color(0xFF1A1512) else Color.White,
        primaryContainer = pack.primary.copy(alpha = 0.20f),
        background = pack.background,
        onBackground = pack.ink,
        surface = pack.surface,
        onSurface = pack.ink
    )
    val final = if (highContrast) scheme.copy(
        outline = if (effectiveDark) Color(0xFFC9BCB0) else Color(0xFF5A4A3E),
        onSurfaceVariant = if (effectiveDark) Color.White else Color(0xFF1A1512),
        surfaceVariant = if (effectiveDark) Color(0xFF332E29) else Color(0xFFE3D7CB)
    ) else scheme
    MaterialTheme(
        colorScheme = final,
        typography = Type,
        shapes = Shapes(
            small = ShapeTokens.Small,
            medium = ShapeTokens.Medium,
            large = ShapeTokens.Large
        ),
        content = content
    )
}
