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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coda.android.AppRuntime
import com.coda.android.ui.components.CodaAsyncCover
import com.coda.android.ui.components.platformBrandColor
import com.coda.android.ui.components.platformDisplayLabel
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
        .map { (provider, items) -> Triple(provider, items.sumOf { it.playCount }, items.sumOf { it.listenMs } / 60_000L) }
        .sortedByDescending { it.second }
    val byArtist = stats.groupBy { it.artist.substringBefore(" /").ifBlank { "未知歌手" } }
        .map { (artist, items) -> Triple(artist, items.sumOf { it.playCount }, items.sumOf { it.listenMs } / 60_000L) }
        .sortedByDescending { it.second }.take(10)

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
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.surfaceElevated)
                        .border(0.5.dp, palette.hairline, RoundedCornerShape(14.dp))
                        .clickable { runtime.clearStats() }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        val insightsBlock: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    KpiCard(Icons.Rounded.Headphones, "累计播放", "$totalPlays", "次", Modifier.weight(1f))
                    KpiCard(Icons.Rounded.Schedule, "累计时长", "$totalMinutes", "分钟", Modifier.weight(1f))
                    KpiCard(Icons.Rounded.LibraryMusic, "涉及曲目", "${stats.size}", "首", Modifier.weight(1f))
                }
                StatsCard("平台分布") {
                    if (byPlatform.isEmpty()) Text("暂无数据", color = palette.textMuted, fontSize = 12.sp)
                    else {
                        val maxPlat = byPlatform.first().second.coerceAtLeast(1)
                        byPlatform.forEach { (provider, count, mins) ->
                            val dot = platformBrandColor(provider)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(dot))
                                    Spacer(Modifier.width(8.dp))
                                    Text(platformDisplayLabel(provider), color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                    Text("$count 次 · $mins 分", color = palette.textSecondary, fontSize = 12.sp)
                                }
                                Box(modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(palette.surfaceElevated)) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(count.toFloat() / maxPlat.toFloat())
                                            .height(5.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(dot)
                                    )
                                }
                            }
                        }
                    }
                }
                StatsCard("常听歌手 Top 10") {
                    if (byArtist.isEmpty()) Text("暂无数据", color = palette.textMuted, fontSize = 12.sp)
                    else {
                        val maxVal = byArtist.first().second.coerceAtLeast(1)
                        byArtist.forEachIndexed { idx, (artist, count, mins) ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        "${idx + 1}. $artist",
                                        color = palette.textPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = if (idx < 3) FontWeight.SemiBold else FontWeight.Normal,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text("$count 次 · $mins 分", color = palette.textSecondary, fontSize = 11.sp)
                                }
                                Box(modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(palette.surfaceElevated)) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(count.toFloat() / maxVal.toFloat())
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(
                                                Brush.horizontalGradient(
                                                    listOf(palette.accent.copy(alpha = 0.72f), palette.accent)
                                                )
                                            )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        val rankingsBlock: @Composable () -> Unit = {
            StatsCard("最常播放单曲 Top 20") {
                if (topSongs.isEmpty()) Text("开始听歌后这里会自动统计", color = palette.textMuted, fontSize = 12.sp)
                else topSongs.forEachIndexed { idx, item ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${idx + 1}",
                            color = if (idx < 3) palette.accent else palette.textMuted,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(24.dp)
                        )
                        CodaAsyncCover(
                            url = item.coverUrl,
                            cornerRadius = 8.dp,
                            modifier = Modifier.size(42.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${item.artist} · ${platformDisplayLabel(item.provider)}", color = palette.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.width(8.dp))
                        Text("${item.playCount} 次", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        if (isWideScreen) {
            // 宽屏双栏独立滚动（对齐鸿蒙截图 6）
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    contentPadding = PaddingValues(bottom = (bottomInsetDp + 120).dp)
                ) { item { insightsBlock() } }
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    contentPadding = PaddingValues(bottom = (bottomInsetDp + 120).dp)
                ) { item { rankingsBlock() } }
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
private fun KpiCard(icon: ImageVector, label: String, value: String, unit: String, modifier: Modifier = Modifier) {
    val palette = LocalCodaPalette.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(palette.surfaceBg)
            .border(0.6.dp, palette.hairline, RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(icon, null, tint = palette.accent, modifier = Modifier.size(14.dp))
            Text(label, color = palette.textSecondary, fontSize = 11.sp, maxLines = 1)
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(value, color = palette.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(unit, color = palette.textMuted, fontSize = 11.sp, modifier = Modifier.padding(bottom = 2.dp))
        }
    }
}

@Composable
private fun StatsCard(title: String, content: @Composable () -> Unit) {
    val palette = LocalCodaPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(palette.surfaceBg)
            .border(0.6.dp, palette.hairline, RoundedCornerShape(18.dp))
            .padding(16.dp)
    ) {
        Text(title, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        content()
    }
}
