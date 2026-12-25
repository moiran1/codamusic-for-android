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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.coda.android.core.model.PlatformPlayRankItem
import com.coda.android.core.model.Song
import com.coda.android.ui.components.CenteredModalContainer
import com.coda.android.ui.components.CodaAsyncCover
import com.coda.android.ui.components.platformBrandColor
import com.coda.android.ui.components.platformDisplayLabel
import com.coda.android.ui.theme.LocalCodaPalette
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

@Composable
fun StatsScreen(
    runtime: AppRuntime,
    isWideScreen: Boolean,
    bottomInsetDp: Int
) {
    val palette = LocalCodaPalette.current
    val stats by runtime.playStats.collectAsState()
    val daily by runtime.dailyListenRecords.collectAsState()
    val hourly by runtime.hourlyListenCounts.collectAsState()
    val accounts by runtime.accounts.collectAsState()

    var activeView by remember { mutableIntStateOf(0) } // 0: 本地统计 | 1: 平台周榜 | 2: 平台总榜
    var trendDays by remember { mutableIntStateOf(7) }
    var trendMetric by remember { mutableIntStateOf(0) } // 0: 时长 | 1: 次数
    var songRankMode by remember { mutableIntStateOf(0) } // 0: 按次数 | 1: 按时长
    var showClearConfirm by remember { mutableStateOf(false) }

    var platformRank by remember { mutableStateOf<List<PlatformPlayRankItem>>(emptyList()) }
    var loadingPlatform by remember { mutableStateOf(false) }

    LaunchedEffect(activeView, accounts.size) {
        if (activeView == 0) return@LaunchedEffect
        val loggedInIds = accounts.map { it.provider }.toSet()
        if (loggedInIds.isEmpty()) {
            platformRank = emptyList()
            return@LaunchedEffect
        }
        loadingPlatform = true
        val week = activeView == 1
        val targets = runtime.pluginManager.getEnabledPlatforms().filter { it.sourceId in loggedInIds }
        val results = coroutineScope {
            targets.map { p ->
                async {
                    withTimeoutOrNull(4_500L) {
                        runCatching { p.getPlatformPlayRank(week) }.getOrNull().orEmpty()
                    }.orEmpty()
                }
            }.awaitAll()
        }
        platformRank = results.firstOrNull { it.isNotEmpty() }.orEmpty()
        loadingPlatform = false
    }

    val totalPlays = stats.sumOf { it.playCount }
    val totalMinutes = stats.sumOf { it.listenMs } / 60_000L
    val topSongs = remember(stats, songRankMode) {
        if (songRankMode == 0) stats.sortedByDescending { it.playCount }.take(20)
        else stats.sortedByDescending { it.listenMs }.take(20)
    }
    val topSongQueue = remember(topSongs) {
        topSongs.map { st ->
            Song(
                id = st.key.substringAfter(":"),
                provider = st.provider.ifBlank { st.key.substringBefore(":") },
                title = st.title,
                artists = if (st.artist.isNotBlank()) listOf(com.coda.android.core.model.ArtistCredit(name = st.artist)) else emptyList(),
                coverUrl = st.coverUrl
            )
        }
    }
    val byPlatform = stats.groupBy { it.provider.ifBlank { "未知" } }
        .map { (provider, items) -> Triple(provider, items.sumOf { it.playCount }, items.sumOf { it.listenMs } / 60_000L) }
        .sortedByDescending { it.second }
    val byArtist = stats.groupBy { it.artist.substringBefore(" /").ifBlank { "未知歌手" } }
        .map { (artist, items) -> Triple(artist, items.sumOf { it.playCount }, items.sumOf { it.listenMs } / 60_000L) }
        .sortedByDescending { it.second }.take(10)
    val byAlbum = stats.filter { it.albumName.isNotBlank() }
        .groupBy { it.albumName }
        .map { (album, items) -> Triple(album, items.sumOf { it.playCount }, items.firstOrNull()?.coverUrl) }
        .sortedByDescending { it.second }.take(10)

    Column(modifier = Modifier.fillMaxSize().background(palette.canvasBg).statusBarsPadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("听歌统计", color = palette.textPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            if (activeView == 0 && stats.isNotEmpty()) {
                Text(
                    "清空",
                    color = palette.danger,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.surfaceElevated)
                        .border(0.5.dp, palette.hairline, RoundedCornerShape(14.dp))
                        .clickable { showClearConfirm = true }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        // 视角切换：本地统计 / 平台周榜 / 平台总榜
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("本地统计", "平台周榜", "平台总榜").forEachIndexed { idx, lbl ->
                val active = activeView == idx
                Text(
                    lbl,
                    color = if (active) palette.accentTextOn else palette.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (active) palette.accent else palette.surfaceElevated)
                        .clickable { activeView = idx }
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }

        if (activeView != 0) {
            if (loadingPlatform) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = palette.accent) }
            } else if (platformRank.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("暂无平台听歌排行（需登录支持 coda.stats@1 的平台）", color = palette.textMuted, fontSize = 13.sp, modifier = Modifier.padding(24.dp))
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp),
                    contentPadding = PaddingValues(top = 10.dp, bottom = (bottomInsetDp + 120).dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        StatsCard(if (activeView == 1) "平台近一周排行" else "平台历史总榜") {
                            platformRank.forEachIndexed { idx, item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { runtime.player.playQueue(platformRank.map { it.song }, idx) }
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("${idx + 1}", color = if (idx < 3) palette.accent else palette.textMuted, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(24.dp))
                                    CodaAsyncCover(item.song.coverUrl, cornerRadius = 8.dp, modifier = Modifier.size(40.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.song.title, color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(item.song.artistText, color = palette.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Text(if (item.playCount > 0) "${item.playCount} 次" else "${item.score} 分", color = palette.accent, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val insightsBlock: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        KpiCard(Icons.Rounded.Headphones, "累计播放", "$totalPlays", "次", Modifier.weight(1f))
                        KpiCard(Icons.Rounded.Schedule, "累计时长", "$totalMinutes", "分钟", Modifier.weight(1f))
                        KpiCard(Icons.Rounded.LibraryMusic, "涉及曲目", "${stats.size}", "首", Modifier.weight(1f))
                    }

                    // 7 / 30 天听歌趋势柱状图
                    StatsCard("听歌趋势") {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                            MiniToggle("7天", trendDays == 7) { trendDays = 7 }
                            MiniToggle("30天", trendDays == 30) { trendDays = 30 }
                            Spacer(Modifier.weight(1f))
                            MiniToggle("时长", trendMetric == 0) { trendMetric = 0 }
                            MiniToggle("次数", trendMetric == 1) { trendMetric = 1 }
                        }
                        val slice = daily.takeLast(trendDays)
                        if (slice.isEmpty()) Text("暂无趋势数据", color = palette.textMuted, fontSize = 12.sp)
                        else {
                            val maxVal = slice.maxOfOrNull { if (trendMetric == 0) it.listenMs else it.playCount.toLong() }?.coerceAtLeast(1L) ?: 1L
                            Row(
                                modifier = Modifier.fillMaxWidth().height(84.dp),
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                verticalAlignment = Alignment.Bottom
                            ) {
                                slice.forEach { d ->
                                    val v = if (trendMetric == 0) d.listenMs else d.playCount.toLong()
                                    val ratio = (v.toFloat() / maxVal.toFloat()).coerceIn(0.06f, 1f)
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight(ratio)
                                            .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                            .background(palette.accent.copy(alpha = 0.85f))
                                    )
                                }
                            }
                        }
                    }

                    // 24 小时作息时段分布
                    StatsCard("作息时段分布 (24h)") {
                        val maxH = (hourly.maxOrNull() ?: 1).coerceAtLeast(1)
                        Row(
                            modifier = Modifier.fillMaxWidth().height(54.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.Bottom
                        ) {
                            hourly.forEachIndexed { h, cnt ->
                                val ratio = (cnt.toFloat() / maxH.toFloat()).coerceIn(if (cnt > 0) 0.12f else 0.04f, 1f)
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(ratio)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(if (cnt > 0) palette.accent else palette.surfaceElevated)
                                )
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                            Text("0时", color = palette.textMuted, fontSize = 9.sp)
                            Spacer(Modifier.weight(1f))
                            Text("6时", color = palette.textMuted, fontSize = 9.sp)
                            Spacer(Modifier.weight(1f))
                            Text("12时", color = palette.textMuted, fontSize = 9.sp)
                            Spacer(Modifier.weight(1f))
                            Text("18时", color = palette.textMuted, fontSize = 9.sp)
                            Spacer(Modifier.weight(1f))
                            Text("23时", color = palette.textMuted, fontSize = 9.sp)
                        }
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
                                        Box(modifier = Modifier.fillMaxWidth(count.toFloat() / maxPlat.toFloat()).height(5.dp).clip(RoundedCornerShape(3.dp)).background(dot))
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
                                        Text("${idx + 1}. $artist", color = palette.textPrimary, fontSize = 13.sp, fontWeight = if (idx < 3) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("$count 次 · $mins 分", color = palette.textSecondary, fontSize = 11.sp)
                                    }
                                    Box(modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(palette.surfaceElevated)) {
                                        Box(modifier = Modifier.fillMaxWidth(count.toFloat() / maxVal.toFloat()).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Brush.horizontalGradient(listOf(palette.accent.copy(alpha = 0.72f), palette.accent))))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val rankingsBlock: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatsCard("常听单曲 Top 20") {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            MiniToggle("按次数", songRankMode == 0) { songRankMode = 0 }
                            MiniToggle("按时长", songRankMode == 1) { songRankMode = 1 }
                            Spacer(Modifier.weight(1f))
                            if (topSongQueue.isNotEmpty()) {
                                Text("播放全部", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.clickable { runtime.player.playQueue(topSongQueue, 0) })
                            }
                        }
                        if (topSongs.isEmpty()) Text("开始听歌后这里会自动统计", color = palette.textMuted, fontSize = 12.sp)
                        else topSongs.forEachIndexed { idx, item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { runtime.player.playQueue(topSongQueue, idx) }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("${idx + 1}", color = if (idx < 3) palette.accent else palette.textMuted, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(24.dp))
                                CodaAsyncCover(url = item.coverUrl, cornerRadius = 8.dp, modifier = Modifier.size(42.dp))
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.title, color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${item.artist} · ${platformDisplayLabel(item.provider)}", color = palette.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (songRankMode == 0) "${item.playCount} 次" else "${item.listenMs / 60_000L} 分",
                                    color = palette.accent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    if (byAlbum.isNotEmpty()) {
                        StatsCard("常听专辑 Top 10") {
                            byAlbum.forEachIndexed { idx, (album, count, cover) ->
                                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("${idx + 1}", color = if (idx < 3) palette.accent else palette.textMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(22.dp))
                                    CodaAsyncCover(cover, cornerRadius = 8.dp, modifier = Modifier.size(36.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Text(album, color = palette.textPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Text("$count 次", color = palette.textSecondary, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }

            if (isWideScreen) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    LazyColumn(modifier = Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(bottom = (bottomInsetDp + 120).dp)) { item { insightsBlock() } }
                    LazyColumn(modifier = Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(bottom = (bottomInsetDp + 120).dp)) { item { rankingsBlock() } }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp),
                    contentPadding = PaddingValues(top = 8.dp, bottom = (bottomInsetDp + 120).dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item { insightsBlock() }
                    item { rankingsBlock() }
                }
            }
        }

        if (showClearConfirm) {
            CenteredModalContainer(title = "清空本地听歌统计？", onDismiss = { showClearConfirm = false }) {
                Text("清空后将删除所有本地播放次数、时长、趋势图与时段分布（不会影响歌单与红心喜欢）。", color = palette.textSecondary, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { showClearConfirm = false },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated, contentColor = palette.textPrimary),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text("取消") }
                    Button(
                        onClick = {
                            runtime.clearStats()
                            showClearConfirm = false
                            runtime.showToast("已清空本地听歌统计")
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.danger, contentColor = androidx.compose.ui.graphics.Color.White),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text("确认清空") }
                }
            }
        }
    }
}

@Composable
private fun MiniToggle(label: String, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalCodaPalette.current
    Text(
        label,
        color = if (selected) palette.accent else palette.textSecondary,
        fontSize = 11.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) palette.accentSoft else palette.surfaceElevated)
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 4.dp)
    )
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
