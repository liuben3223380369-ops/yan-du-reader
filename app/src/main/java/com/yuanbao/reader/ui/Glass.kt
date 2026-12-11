@file:OptIn(ExperimentalMaterial3Api::class)

package com.yuanbao.reader.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * 液态玻璃质感层（完整版本 · 2026 视觉语言）。
 *
 * 不依赖系统版本或私有 blur API：用多层半透明渐变 + 顶部高光 + 边缘折射亮线
 * 在 Compose 自绘里近似「光穿过玻璃」的观感，深浅主题与高对比都能用。
 * 减少动效 / 高对比时自动退化为纯色卡片，不牺牲可读性。
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.primary,
    reduceMotion: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(Expressive.Shape.extraLargeIncreased.dp)
    val surface = MaterialTheme.colorScheme.surface
    val highContrast = MaterialTheme.colorScheme.surfaceVariant == surface
    // 折射层：主色微光斜向扫过 + 白色高光带 + 底部暗边，叠在半透明底色上
    val glass = if (reduceMotion || highContrast) {
        Brush.linearGradient(listOf(surface, surface))
    } else {
        Brush.linearGradient(
            listOf(
                tint.copy(alpha = 0.20f),
                surface.copy(alpha = 0.92f),
                Color.White.copy(alpha = 0.22f),
                tint.copy(alpha = 0.10f)
            )
        )
    }
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        border = BorderStroke(1.dp,
            if (reduceMotion || highContrast) MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
            else Color.White.copy(alpha = 0.55f))
    ) {
        Column(
            Modifier.background(glass, shape).padding(16.dp),
            content = content
        )
    }
}
