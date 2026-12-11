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
private fun StatsScreen(state: ReaderState) {
    val s = state.store.stats()
    val total = s.dayMinutes.values.sum()
    val streak = s.dayMinutes.keys.sortedDescending().takeWhile { true }.size
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Text("共阅读 $total 分钟", fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
        Text("记录 ${s.dayMinutes.size} 天 · 笔记 ${state.store.notes().size} 条 · 书签 ${state.store.bookmarks().size} 个",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
        Text("阅读热力图", fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(10.dp))
        val days = s.dayMinutes.entries.sortedByDescending { it.key }.take(70)
        if (days.isEmpty()) {
            Text("还没有阅读记录，去书架打开一本书吧。", fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(22.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(days) { (_, v) ->
                    val alpha = (v / 60f).coerceIn(0.12f, 1f)
                    Box(Modifier.size(20.dp).clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = alpha)))
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Text("最近阅读", fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
        LazyColumn {
            items(state.books.sortedByDescending { it.lastReadAt }.take(10)) { b ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Text(b.name, modifier = Modifier.weight(1f), fontSize = 13.sp)
                    val p = state.store.progress(b.id)
                    Text("第 ${p.chapterIndex + 1} 章", fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

