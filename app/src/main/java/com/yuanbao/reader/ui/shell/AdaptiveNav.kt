package com.yuanbao.reader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * M3 Expressive flexible navigation bar：64dp（旧 baseline 80dp 已不推荐）。
 * 3–5 个目的地、active indicator 56×32 的药丸、无阴影，手势区不画背景。
 * 番茄小说 2026 版 5–6 tab 且含变现入口是反面案例，砚读保持 4 个。
 */
private data class NavItem(val target: Screen, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

private val NavItems = listOf(
    NavItem(Screen.Bookshelf, "书架", Icons.Default.Home),
    NavItem(Screen.Discover, "分类", Icons.Default.Search),
    NavItem(Screen.Stats, "统计", Icons.Default.DateRange),
    NavItem(Screen.Settings, "我的", Icons.Default.Settings)
)

@Composable
fun SlimBottomNav(current: Screen, onSelect: (Screen) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(64.dp)
            .background(MaterialTheme.colorScheme.surface),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        NavItems.forEach { item ->
            val selected = current == item.target
            Column(
                Modifier.weight(1f).fillMaxHeight()
                    .clickable { onSelect(item.target) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    Modifier.size(56.dp, 32.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (selected) MaterialTheme.colorScheme.secondaryContainer
                            else Color.Transparent
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        item.icon, contentDescription = item.label,
                        modifier = Modifier.size(22.dp),
                        tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    item.label, fontSize = 10.sp,
                    color = if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** 手势导航栏透明占位：高度由系统 insets 决定，绝不写死 24dp/48dp。 */
@Composable
fun GestureSpacer() {
    Box(Modifier.fillMaxWidth().gestureSpacer())
}
