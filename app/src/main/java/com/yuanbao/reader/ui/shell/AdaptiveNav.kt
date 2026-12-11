package com.yuanbao.reader.ui

import androidx.compose.foundation.background
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * M3 Expressive flexible navigation bar：64dp（旧 baseline 80dp 已不推荐）。
 * v4.6 五个目的地：书架 / 首页 / 分类 / 搜索 / 我的，统计收进「我的」二级。
 * 统一用印章式汉字字标（新中式），不引入未验证的图标资源；
 * active indicator 56×32 药丸 + spring 缩放，手势区不画背景。
 */
private data class NavItem(val target: Screen, val label: String, val glyph: String)

private val NavItems = listOf(
    NavItem(Screen.Bookshelf, "书架", "架"),
    NavItem(Screen.Home, "首页", "首"),
    NavItem(Screen.Category, "分类", "类"),
    NavItem(Screen.Search, "搜索", "搜"),
    NavItem(Screen.Settings, "我的", "我")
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
            val scale by animateFloatAsState(
                targetValue = if (selected) 1.06f else 1f,
                animationSpec = Expressive.spatialFast, label = "navPill"
            )
            Column(
                Modifier.weight(1f).fillMaxHeight()
                    .clickable { onSelect(item.target) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    Modifier.size(56.dp, 32.dp)
                        .graphicsLayer { scaleX = scale; scaleY = scale }
                        .clip(RoundedCornerShape(Expressive.Shape.large.dp))
                        .background(
                            if (selected) MaterialTheme.colorScheme.secondaryContainer
                            else Color.Transparent
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        item.glyph, fontSize = if (selected) 17.sp else 15.sp,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Serif,
                        fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold
                            else androidx.compose.ui.text.font.FontWeight.Normal,
                        color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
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
