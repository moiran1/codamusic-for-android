package com.coda.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coda.android.AppRuntime
import com.coda.android.ui.theme.LocalCodaPalette

@Composable
fun StatsScreen(
    runtime: AppRuntime,
    isWideScreen: Boolean,
    bottomInsetDp: Int
) {
    val palette = LocalCodaPalette.current
    val stats by runtime.playStats.collectAsState()

    val totalPlays = stats.sumOf { it.playCount }
    val totalMinutes = stats.sumOf { it.listenMs } / 60_000L
    val topSongs = stats.sortedByDescending { it.playCount }.take(20)
    val byPlatform = stats.groupBy { it.provider.ifBlank { "未知" } }
        .mapValues { e -> e.value.sumOf { it.playCount } }
        .entries.sortedByDescending { it.value }
    val byArtist = stats.groupBy { it.artist.substringBefore(" /").ifBlank { "未知歌手" } }
        .mapValues { e -> e.value.sumOf { it.playCount } }
        .entries.sortedByDescending { it.value }.take(10)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvasBg)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("听歌统计", color = palette.textPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            if (stats.isNotEmpty()) {
                Text(
                    "清空",
                    color = palette.danger,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.surfaceElevated)
                        .clickable { runtime.clearStats() }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        val insightsBlock: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    KpiCard("累计播放", "$totalPlays 次", Modifier.weight(1f))
                    KpiCard("累计时长", "$totalMinutes 分钟", Modifier.weight(1f))
                    KpiCard("涉及歌曲", "${stats.size} 首", Modifier.weight(1f))
                }
                StatsCard("常听歌手 Top 10") {
                    if (byArtist.isEmpty()) Text("暂无数据", color = palette.textMuted, fontSize = 12.sp)
                    else {
                        val maxVal = byArtist.first().value.coerceAtLeast(1)
                        byArtist.forEachIndexed { idx, entry ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Text("${idx + 1}. ${entry.key}", color = palette.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${entry.value} 次", color = palette.accent, fontSize = 12.sp)
                            }
                            Spacer(Modifier.height(3.dp))
                            Box(
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(palette.surfaceElevated)
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxWidth(entry.value.toFloat() / maxVal.toFloat()).height(5.dp).clip(RoundedCornerShape(3.dp)).background(palette.accent)
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                    }
                }
                StatsCard("平台分布") {
                    if (byPlatform.isEmpty()) Text("暂无数据", color = palette.textMuted, fontSize = 12.sp)
                    else byPlatform.forEach { e ->
                        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                            Text(e.key, color = palette.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            Text("${e.value} 次", color = palette.textSecondary, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        val rankingsBlock: @Composable () -> Unit = {
            StatsCard("最常播放单曲 Top 20") {
                if (topSongs.isEmpty()) Text("开始听歌后这里会自动统计", color = palette.textMuted, fontSize = 12.sp)
                else topSongs.forEachIndexed { idx, item ->
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${idx + 1}", color = if (idx < 3) palette.accent else palette.textMuted, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, color = palette.textPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${item.artist} · ${item.provider}", color = palette.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text("${item.playCount} 次", color = palette.accent, fontSize = 12.sp)
                    }
                }
            }
        }

        if (isWideScreen) {
            // 宽屏双栏独立滚动（对齐鸿蒙 v0.8.4 方案 2）
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    contentPadding = PaddingValues(bottom = (bottomInsetDp + 120).dp)
                ) {
                    item { insightsBlock() }
                }
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    contentPadding = PaddingValues(bottom = (bottomInsetDp + 120).dp)
                ) {
                    item { rankingsBlock() }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp),
                contentPadding = PaddingValues(bottom = (bottomInsetDp + 120).dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item { insightsBlock() }
                item { rankingsBlock() }
            }
        }
    }
}

@Composable
private fun KpiCard(label: String, value: String, modifier: Modifier = Modifier) {
    val palette = LocalCodaPalette.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(palette.surfaceBg)
            .border(0.5.dp, palette.hairline, RoundedCornerShape(14.dp))
            .padding(12.dp)
    ) {
        Text(label, color = palette.textSecondary, fontSize = 11.sp)
        Spacer(Modifier.height(4.dp))
        Text(value, color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun StatsCard(title: String, content: @Composable () -> Unit) {
    val palette = LocalCodaPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(palette.surfaceBg)
            .border(0.5.dp, palette.hairline, RoundedCornerShape(16.dp))
            .padding(14.dp)
    ) {
        Text(title, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        content()
    }
}
