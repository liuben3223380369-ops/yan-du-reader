package com.yuanbao.reader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 行尾三态互斥：开关 / 状态摘要 / 跳转箭头，永远只出现一个。 */
enum class RowTail { Switch, Summary, Chevron }

/**
 * 分级分类卡片：一级分区容器。
 * 番茄调研结论：卡片分组番茄本身没有，是砚读自己的设计；
 * 但「行尾三态互斥」与「面板 7 组 : 二级页 1:2」直接借自其清单排版。
 */
@Composable
fun CategoryCard(
    title: String,
    caption: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        Modifier.fillMaxWidth(),
        shape = ShapeTokens.Large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
        )
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(title, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
            if (caption != null) {
                Spacer(Modifier.height(2.dp))
                Text(caption, fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(6.dp))
            content()
        }
    }
}

@Composable
fun ProfileRow(
    label: String,
    summary: String? = null,
    tail: RowTail = RowTail.Chevron,
    checked: Boolean = false,
    onCheckedChange: ((Boolean) -> Unit)? = null,
    onClick: () -> Unit = {}
) {
    val clickable = tail != RowTail.Switch
    Row(
        Modifier.fillMaxWidth()
            .clip(ShapeTokens.Small)
            .then(if (clickable) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 4.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 13.sp)
            if (summary != null) {
                Spacer(Modifier.height(2.dp))
                Text(summary, fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1)
            }
        }
        when (tail) {
            RowTail.Switch -> Switch(
                checked = checked,
                onCheckedChange = { onCheckedChange?.invoke(it) }
            )
            RowTail.Summary -> Text(summary ?: "", fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            RowTail.Chevron -> Text("›", fontSize = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        shape = ShapeTokens.Medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
        )
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(title, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

/** 背景纹理只作用于绘制层，不参与 TextMeasurer 测量。 */
fun textureBrush(id: Int): Brush = when (id) {
    1 -> Brush.verticalGradient(
        listOf(Color.Transparent, Color(0x0A6B5A45), Color.Transparent, Color(0x086B5A45))
    )
    2 -> Brush.linearGradient(
        listOf(Color.Transparent, Color(0x0C7C9A6B), Color.Transparent, Color(0x087C9A6B))
    )
    else -> Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
}

/** 阅读页底栏入口：线性极简符号 + 文字，只做淡入淡出，不位移干扰正文。 */
@Composable
fun ChromeEntry(
    glyph: String,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier.clickable(onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(glyph, fontSize = 20.sp, color = Color(0xFFEDE6DF), lineHeight = 22.sp)
        Spacer(Modifier.height(2.dp))
        Text(label, fontSize = 10.sp, color = Color(0xFFB9AEA3))
    }
}

@Composable
fun SettingSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    onChange: (Float) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 12.sp, modifier = Modifier.width(76.dp))
        Text(valueText, fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Slider(value = value, onValueChange = onChange, valueRange = range,
        modifier = Modifier.height(28.dp))
}

@Composable
fun SettingSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun SettingRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(ShapeTokens.Small)
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text("›", fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun StylePill(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(ShapeTokens.Medium)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, fontSize = 16.sp) }
}

@Composable
fun ColorDot(color: Color, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(34.dp).clip(androidx.compose.foundation.shape.CircleShape)
            .background(color)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary
                else Color(0x33000000),
                shape = androidx.compose.foundation.shape.CircleShape
            )
            .clickable(onClick = onClick)
    )
}

@Composable
fun TextureSwatch(
    label: String, id: Int, selected: Boolean, onClick: () -> Unit
) {
    Box(
        Modifier.height(40.dp).clip(ShapeTokens.Small)
            .background(textureBrush(id))
            .border(
                if (selected) 2.dp else 1.dp,
                if (selected) MaterialTheme.colorScheme.primary else Color(0x22000000),
                ShapeTokens.Small
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(label, fontSize = 10.sp, textAlign = TextAlign.Center) }
}
