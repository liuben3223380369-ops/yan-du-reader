@file:OptIn(ExperimentalMaterial3Api::class)

package com.yuanbao.reader.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuanbao.reader.R
import kotlinx.coroutines.delay

/** 启动字标：书法感衬线字 + 印章色块 + 淡入，1.5s 后进入主界面。 */
@Composable
fun SplashScreen(onFinish: () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        shown = true
        delay(1500)
        onFinish()
    }
    val a by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(Motion.Splash), label = "splash"
    )
    Box(
        Modifier.fillMaxSize().background(Paper.Paper),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.alpha(a).offset(y = (-18).dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Image(
                painter = painterResource(R.mipmap.ic_launcher_foreground),
                contentDescription = "砚读",
                modifier = Modifier.size(112.dp)
            )
            Spacer(Modifier.height(18.dp))
            Text(
                "砚 读",
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 38.sp,
                letterSpacing = 10.sp,
                color = Paper.Ink
            )
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(28.dp).height(1.dp).background(Paper.Line))
                Spacer(Modifier.width(10.dp))
                Text("一页一世界", fontSize = 11.sp, letterSpacing = 3.sp, color = Paper.Subtle)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.width(28.dp).height(1.dp).background(Paper.Line))
            }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 42.dp).alpha(a),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier.size(26.dp).clip(RoundedCornerShape(5.dp)).background(Paper.Accent),
                contentAlignment = Alignment.Center
            ) {
                Text("砚", fontFamily = FontFamily.Serif, fontSize = 15.sp, color = Color.White)
            }
            Spacer(Modifier.height(8.dp))
            Text("公版 · 自有 · 安静地读", fontSize = 10.sp,
                letterSpacing = 1.sp, color = Paper.Subtle)
        }
    }
}
