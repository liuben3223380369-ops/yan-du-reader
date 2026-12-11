@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalAnimationApi::class)

package com.yuanbao.reader.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuanbao.reader.R
import com.yuanbao.reader.content.ContentPipeline
import com.yuanbao.reader.model.*
import com.yuanbao.reader.source.SearchEvent
import com.yuanbao.reader.source.SourceEngine
import com.yuanbao.reader.store.Store
import com.yuanbao.reader.sync.SyncFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

@Composable
private fun BookshelfScreen(state: ReaderState, spec: LayoutSpec, onOpen: (Book) -> Unit) {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { state.importLocal(ctx, it) }
    }
    var pendingDelete by remember { mutableStateOf<Book?>(null) }
    var listMode by remember { mutableStateOf(false) }   // 网格 / 列表双形态
    var ready by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }
    val reduce = spec.reduceMotion
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(if (reduce) 0L else 260L)
        ready = true
        shown = true
    }

    // 空态插画缓慢呼吸，不是一张死图
    val breathe = rememberInfiniteTransition(label = "emptyBreath")
    val breath by breathe.animateFloat(
        initialValue = 1f, targetValue = if (reduce) 1f else 1.035f,
        animationSpec = infiniteRepeatable(
            animation = tween(2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ), label = "breath"
    )

    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            confirmButton = {
                TextButton(onClick = { pendingDelete?.let { state.removeBook(it) }; pendingDelete = null }) { Text("移出") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } },
            title = { Text("移出书架") },
            text = { Text("《${pendingDelete?.name}》将从书架移除，缓存与笔记保留。") }
        )
    }

    Box(Modifier.fillMaxSize()) {
        if (!ready) {
            SkeletonShelf(spec)
        } else if (state.books.isEmpty()) {
            Column(
                Modifier.align(Alignment.Center).padding(32.dp)
                    .staggeredEnter(0, shown, reduce),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Image(
                    painter = painterResource(R.drawable.empty_shelf),
                    contentDescription = "空书架",
                    modifier = Modifier.size(220.dp).clip(ShapeTokens.Medium)
                        .graphicsLayer { scaleX = breath; scaleY = breath }
                )
                Spacer(Modifier.height(18.dp))
                Text("书架空空", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                Text("导入自有 TXT / EPUB，或去「发现」配置书源。\n应用不预置任何内容与书源。",
                    fontSize = 12.sp, lineHeight = 20.sp, textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = { launcher.launch(arrayOf("text/plain", "application/epub+zip", "*/*")) },
                    shape = ShapeTokens.Medium
                ) { Text("导入本地书籍") }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(if (listMode) 1 else spec.gridColumns),
                contentPadding = PaddingValues(
                    horizontal = spec.horizontalMarginDp.dp, vertical = 12.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("共 ${state.books.size} 册", fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.weight(1f))
                        AssistChip(
                            onClick = { listMode = !listMode },
                            label = { Text(if (listMode) "▤ 列表" else "▦ 网格", fontSize = 10.sp) },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                            )
                        )
                        Spacer(Modifier.width(6.dp))
                        // 让动态适配可见：列数/栏位/横竖屏随窗口实时变化
                    }
                }
                itemsIndexed(state.books, key = { _, b -> b.id }) { index, book ->
                    val src = remember { MutableInteractionSource() }
                    val p = state.store.progress(book.id)
                    val total = state.store.chapters(book.id).size.coerceAtLeast(1)
                    val ratio = (p.chapterIndex.toFloat() / total).coerceIn(0f, 1f)
                    Column(
                        modifier = Modifier
                            .staggeredEnter(index, shown, reduce)
                            .combinedClickable(
                                interactionSource = src,
                                indication = null,
                                onClick = { onOpen(book) },
                                onLongClick = { pendingDelete = book }
                            )
                            .pressable(src, reduce)
                    ) {
                        Box(
                            Modifier.fillMaxWidth()
                                .height(if (listMode) 108.dp else spec.coverHeightDp.dp)
                                .clip(ShapeTokens.Cover)
                        ) {
                            Image(
                                painter = painterResource(R.drawable.paper_cover),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                Modifier.fillMaxHeight().width(9.dp)
                                    .background(Brush.horizontalGradient(
                                        listOf(Color(0x3A4A3527), Color(0x00000000))
                                    ))
                            )
                            Box(Modifier.fillMaxHeight().width(2.dp)
                                .background(Paper.Accent.copy(alpha = 0.55f)))
                            Column(
                                Modifier.align(Alignment.Center).padding(start = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(book.name.take(1), fontFamily = FontFamily.Serif,
                                    fontSize = (spec.coverHeightDp * 0.29f).sp,
                                    color = Paper.WoodDeep, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(6.dp))
                                Box(Modifier.width(22.dp).height(1.dp)
                                    .background(Paper.Accent.copy(alpha = 0.5f)))
                                Spacer(Modifier.height(5.dp))
                                Text(book.name.take(4), fontFamily = FontFamily.Serif,
                                    fontSize = 9.sp, letterSpacing = 1.sp,
                                    color = Paper.InkSoft, maxLines = 1)
                            }
                            if (book.origin == "local") {
                                Box(
                                    Modifier.align(Alignment.TopEnd).padding(6.dp)
                                        .clip(ShapeTokens.Small)
                                        .background(Paper.Accent.copy(alpha = 0.9f))
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                ) { Text("本地", fontSize = 9.sp, color = Color.White) }
                            }
                            if (ratio > 0f) {
                                LinearProgressIndicator(
                                    progress = ratio,
                                    modifier = Modifier.align(Alignment.BottomCenter)
                                        .fillMaxWidth().height(2.dp),
                                    color = Paper.Accent, trackColor = Color.Transparent
                                )
                            }
                        }
                        Box(
                            Modifier.fillMaxWidth().height(3.dp)
                                .background(Brush.horizontalGradient(
                                    listOf(
                                        Paper.Wood.copy(alpha = 0.22f),
                                        Paper.WoodDeep.copy(alpha = 0.42f),
                                        Paper.Wood.copy(alpha = 0.22f)
                                    )
                                ))
                        )
                        Spacer(Modifier.height(7.dp))
                        Text(book.name, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(book.author.ifBlank { "佚名" }, fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            if (ratio > 0f) "已读 ${(ratio * 100).toInt()}%" else "未读",
                            fontSize = 10.sp,
                            color = if (ratio > 0f) Paper.Accent
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        // 列表态信息密度必须高于网格态，否则双形态没有意义
                        if (listMode) {
                            Spacer(Modifier.height(5.dp))
                            Text(
                                "$total 章 · ${book.author.ifBlank { "佚名" }} · " +
                                    if (book.origin == "local") "本地导入" else "书源",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = ratio,
                                modifier = Modifier.fillMaxWidth().height(3.dp),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        }
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = ready,
            modifier = Modifier.align(Alignment.BottomEnd).padding(18.dp),
            enter = scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium)) + fadeIn(),
            exit = scaleOut() + fadeOut()
        ) {
            FloatingActionButton(
                onClick = { launcher.launch(arrayOf("text/plain", "application/epub+zip", "*/*")) },
                containerColor = MaterialTheme.colorScheme.primary
            ) { Icon(Icons.Default.Add, contentDescription = "导入") }
        }
    }
}

