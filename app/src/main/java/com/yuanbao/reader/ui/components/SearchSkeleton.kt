package com.yuanbao.reader.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

/** v4.5：搜索等待时的骨架占位——与结果卡片同尺寸，结果一到就逐张替换，不白屏、不预铺空壳。 */
@Composable
fun SearchSkeletonCard() {
    val infinite = rememberInfiniteTransition(label = "skeleton")
    val alpha by infinite.animateFloat(
        initialValue = 0.28f, targetValue = 0.72f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ), label = "alpha"
    )
    val tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha)
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
    ) {
        Row(Modifier.padding(10.dp)) {
            Box(Modifier.size(width = 58.dp, height = 80.dp).clip(RoundedCornerShape(6.dp))
                .background(tint))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Box(Modifier.fillMaxWidth(0.62f).height(14.dp).clip(RoundedCornerShape(3.dp))
                    .background(tint))
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth(0.38f).height(10.dp).clip(RoundedCornerShape(3.dp))
                    .background(tint))
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(3.dp))
                    .background(tint))
                Spacer(Modifier.height(5.dp))
                Box(Modifier.fillMaxWidth(0.74f).height(10.dp).clip(RoundedCornerShape(3.dp))
                    .background(tint))
            }
        }
    }
}
