package com.yuanbao.reader.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** 纸感设计体系：暖白 / 墨黑双色阶，深色模式独立调色而不是简单反色。 */
object Paper {
    val Paper = Color(0xFFFAF6F2)
    val PaperDark = Color(0xFF161412)
    val Ink = Color(0xFF2B2622)
    val InkDark = Color(0xFFEDE6DF)
    val Accent = Color(0xFF8C5B3F)
    val AccentDark = Color(0xFFD9A57E)
    val Sepia = Color(0xFFF3E7CE)
    val Green = Color(0xFFE3EFE0)
    val Night = Color(0xFF111418)
    val Subtle = Color(0xFF9C8F84)
    val SubtleDark = Color(0xFF7C736B)
    val Line = Color(0xFFE7DED6)
    val LineDark = Color(0xFF2E2A27)

    fun background(name: String, dark: Boolean): Color = when {
        dark -> if (name == "night") Night else PaperDark
        name == "sepia" -> Sepia
        name == "green" -> Green
        name == "night" -> Night
        else -> Paper
    }
    fun foreground(name: String, dark: Boolean): Color = when {
        dark || name == "night" -> InkDark
        else -> Ink
    }
}

private val Light = lightColorScheme(
    primary = Paper.Accent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF1E2D6),
    onPrimaryContainer = Paper.Ink,
    secondary = Color(0xFF6E7C6B),
    background = Paper.Paper,
    onBackground = Paper.Ink,
    surface = Paper.Paper,
    onSurface = Paper.Ink,
    surfaceVariant = Color(0xFFF0E9E2),
    onSurfaceVariant = Color(0xFF5C524A),
    outline = Paper.Line
)

private val Dark = darkColorScheme(
    primary = Paper.AccentDark,
    onPrimary = Paper.PaperDark,
    primaryContainer = Color(0xFF493324),
    onPrimaryContainer = Paper.InkDark,
    secondary = Color(0xFF9DB09A),
    background = Paper.PaperDark,
    onBackground = Paper.InkDark,
    surface = Paper.PaperDark,
    onSurface = Paper.InkDark,
    surfaceVariant = Color(0xFF272320),
    onSurfaceVariant = Color(0xFFC3B8AE),
    outline = Paper.LineDark
)

private val Type = Typography(
    titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 22.sp, letterSpacing = 0.4.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 17.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 25.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    labelSmall = TextStyle(fontSize = 11.sp, letterSpacing = 0.6.sp)
)

@Composable
fun PerfectReaderTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) Dark else Light,
        typography = Type,
        content = content
    )
}
