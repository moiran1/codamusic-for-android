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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coda.android.AppRuntime
import com.coda.android.core.model.DetailRouteTarget
import com.coda.android.core.model.Playlist
import com.coda.android.core.model.Song
import com.coda.android.ui.components.CodaAsyncCover
import com.coda.android.ui.components.CodaSongRow
import com.coda.android.ui.components.PlatformTag
import com.coda.android.ui.components.platformDisplayLabel
import com.coda.android.ui.theme.LocalCodaPalette
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch

private const val HOME_TAB_ALL = "__all__"

@Composable
fun HomeScreen(
    runtime: AppRuntime,
    bottomInsetDp: Int,
    onOpenDetail: (DetailRouteTarget) -> Unit,
    onGoSettings: () -> Unit
) {
    val palette = LocalCodaPalette.current
    val scope = rememberCoroutineScope()
    val pluginVersion by runtime.pluginManager.version.collectAsState()
    val likedSongs by runtime.likedSongs.collectAsState()
    val playerUi by runtime.player.uiState.collectAsState()
    val currentKey = playerUi.currentSong?.stableKey
    val platforms = remember(pluginVersion) { runtime.pluginManager.getEnabledPlatforms().filter { it.canHome() } }

    var selectedPartition by remember(platforms) {
        mutableStateOf(
            when {
                platforms.isEmpty() -> ""
                platforms.size > 1 -> HOME_TAB_ALL
                else -> platforms.first().sourceId
            }
        )
    }
    var playlists by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var songs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }

    fun loadFeed(partitionId: String) {
        if (partitionId.isEmpty()) return
        loading = true
        scope.launch {
            if (partitionId == HOME_TAB_ALL) {
                val results = platforms.map { p ->
                    async { runCatching { p.getHomeFeed() }.getOrNull() }
                }.awaitAll().filterNotNull()
                playlists = roundRobinPlaylists(results.map { it.playlists })
                songs = roundRobinSongs(results.map { it.songs })
            } else {
                val p = runtime.pluginManager.getPlatform(partitionId)
                if (p != null) {
                    runCatching { p.getHomeFeed() }
                        .onSuccess { feed ->
                            playlists = feed.playlists
                            songs = feed.songs
                        }
                        .onFailure { runtime.showToast("加载发现页失败：${it.message}") }
                }
            }
            loading = false
        }
    }

    LaunchedEffect(selectedPartition, pluginVersion) {
        if (selectedPartition.isNotEmpty()) loadFeed(selectedPartition)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvasBg)
            .statusBarsPadding()
    ) {
        // 顶栏（对齐鸿蒙 HomeTab）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("首页", color = palette.textPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            if (selectedPartition.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.surfaceElevated)
                        .border(0.6.dp, palette.hairlineStrong, RoundedCornerShape(16.dp))
                        .clickable { loadFeed(selectedPartition) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Rounded.Refresh, null, tint = palette.accent, modifier = Modifier.size(14.dp))
                    Text(if (loading) "刷新中" else "刷新", color = palette.textPrimary, fontSize = 12.sp)
                }
            }
        }

        if (platforms.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(28.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(palette.accentSoft)
                            .border(0.8.dp, palette.accentBorder, RoundedCornerShape(22.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.MusicNote, null, tint = palette.accent, modifier = Modifier.size(34.dp))
                    }
                    Text("尚未激活可用音乐平台", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "请前往「设置 → 插件与自定义音源」导入 .codaplugin 插件或洛雪音源脚本",
                        color = palette.textSecondary,
                        fontSize = 13.sp
                    )
                    Button(
                        onClick = onGoSettings,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentTextOn),
                        shape = RoundedCornerShape(20.dp),
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 10.dp)
                    ) { Text("去导入插件", fontSize = 14.sp, fontWeight = FontWeight.Medium) }
                }
            }
        } else {
            // 平台分区胶囊栏（最右侧「全部聚合」Round-Robin 混排）
            LazyRow(
                contentPadding = PaddingValues(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 12.dp)
            ) {
                items(platforms, key = { it.sourceId }) { p ->
                    PartitionChip(
                        label = p.displayName.ifBlank { platformDisplayLabel(p.sourceId) },
                        selected = selectedPartition == p.sourceId,
                        onClick = { selectedPartition = p.sourceId }
                    )
                }
                if (platforms.size > 1) {
                    item(key = HOME_TAB_ALL) {
                        PartitionChip(
                            label = "全部聚合",
                            selected = selectedPartition == HOME_TAB_ALL,
                            onClick = { selectedPartition = HOME_TAB_ALL }
                        )
                    }
                }
            }

            if (loading && playlists.isEmpty() && songs.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = palette.accent)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = (bottomInsetDp + 120).dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // 鸿蒙标志性双列快捷操作按钮（「私人漫游」+「播放精选」）
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(palette.accent)
                                    .clickable {
                                        if (songs.isNotEmpty()) {
                                            val shuffled = songs.shuffled()
                                            runtime.player.playQueue(shuffled, 0)
                                        } else {
                                            runtime.showToast("当前分区暂无可漫游歌曲")
                                        }
                                    },
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, null, tint = palette.accentTextOn, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (selectedPartition == HOME_TAB_ALL) "私人漫游 FM" else "随心漫游",
                                    color = palette.accentTextOn,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(palette.surfaceElevated)
                                    .border(0.6.dp, palette.hairlineStrong, RoundedCornerShape(14.dp))
                                    .clickable {
                                        if (songs.isNotEmpty()) runtime.player.playQueue(songs, 0)
                                        else runtime.showToast("当前分区暂无推荐歌曲")
                                    },
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.PlayArrow, null, tint = palette.textPrimary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("播放精选", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }

                    if (playlists.isNotEmpty()) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("推荐歌单", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                    Spacer(Modifier.weight(1f))
                                    Text("${playlists.size} 个", color = palette.textMuted, fontSize = 11.sp)
                                }
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 18.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(playlists, key = { "${it.provider}:${it.id}" }) { pl ->
                                        HomePlaylistCard(pl) {
                                            onOpenDetail(DetailRouteTarget.PlaylistTarget(pl))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (songs.isNotEmpty()) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("精选单曲", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.weight(1f))
                                Text("共 ${songs.size} 首", color = palette.textMuted, fontSize = 11.sp)
                            }
                        }
                        itemsIndexed(songs, key = { i, s -> "${s.stableKey}:$i" }) { idx, song ->
                            CodaSongRow(
                                song = song,
                                indexNumber = idx + 1,
                                isCurrentPlaying = song.stableKey == currentKey,
                                liked = likedSongs.any { it.stableKey == song.stableKey },
                                onClick = { runtime.player.playQueue(songs, idx) },
                                onToggleLike = { runtime.toggleLike(song) },
                                onAddToPlaylist = { runtime.openPlaylistPicker(song) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PartitionChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalCodaPalette.current
    Text(
        text = label,
        color = if (selected) palette.accentTextOn else palette.textSecondary,
        fontSize = 13.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) palette.accent else palette.surfaceElevated)
            .border(if (selected) 0.dp else 0.5.dp, if (selected) Color.Transparent else palette.hairlineStrong, RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 6.dp)
    )
}

@Composable
private fun HomePlaylistCard(playlist: Playlist, onClick: () -> Unit) {
    val palette = LocalCodaPalette.current
    Column(
        modifier = Modifier
            .width(136.dp)
            .clickable { onClick() },
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(modifier = Modifier.fillMaxWidth().aspectRatio(1f)) {
            CodaAsyncCover(
                url = playlist.coverUrl,
                cornerRadius = 14.dp,
                modifier = Modifier.fillMaxSize()
            )
            if (playlist.provider.isNotBlank()) {
                PlatformTag(
                    provider = playlist.provider,
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(7.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color(0xA6000000))
                    .border(0.6.dp, Color(0x38FFFFFF), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(16.dp))
            }
        }
        Text(
            text = playlist.title,
            color = palette.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 17.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun roundRobinPlaylists(buckets: List<List<Playlist>>): List<Playlist> {
    val maxLen = buckets.maxOfOrNull { it.size } ?: 0
    val out = mutableListOf<Playlist>()
    val seen = mutableSetOf<String>()
    for (i in 0 until maxLen) {
        for (b in buckets) {
            if (i < b.size) {
                val p = b[i]
                if (seen.add("${p.provider}:${p.id}")) out.add(p)
            }
        }
    }
    return out
}

private fun roundRobinSongs(buckets: List<List<Song>>): List<Song> {
    val maxLen = buckets.maxOfOrNull { it.size } ?: 0
    val out = mutableListOf<Song>()
    val seen = mutableSetOf<String>()
    for (i in 0 until maxLen) {
        for (b in buckets) {
            if (i < b.size) {
                val s = b[i]
                if (seen.add(s.stableKey)) out.add(s)
            }
        }
    }
    return out
}
