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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import com.coda.android.ui.components.CenteredModalContainer
import com.coda.android.ui.components.CodaAsyncCover
import com.coda.android.ui.components.CodaSongRow
import com.coda.android.ui.theme.LocalCodaPalette
import kotlinx.coroutines.launch

private data class RecSongEntry(val song: Song, val reason: String)
private data class RecPlaylistEntry(val playlist: Playlist, val reason: String)

@Composable
fun ForYouScreen(
    runtime: AppRuntime,
    bottomInsetDp: Int,
    onOpenDetail: (DetailRouteTarget) -> Unit,
    onGoSettings: () -> Unit
) {
    val palette = LocalCodaPalette.current
    val scope = rememberCoroutineScope()
    val pluginVersion by runtime.pluginManager.version.collectAsState()
    val likedSongs by runtime.likedSongs.collectAsState()
    val localPlaylists by runtime.localPlaylists.collectAsState()
    val dislikedKeys by runtime.dislikedKeys.collectAsState()
    val history by runtime.playHistory.collectAsState()
    val useLiked by runtime.tasteUseLiked.collectAsState()
    val usePlaylists by runtime.tasteUsePlaylists.collectAsState()
    val useHistory by runtime.tasteUseHistory.collectAsState()
    val playerUi by runtime.player.uiState.collectAsState()
    val currentKey = playerUi.currentSong?.stableKey

    var recSongs by remember { mutableStateOf<List<RecSongEntry>>(emptyList()) }
    var recPlaylists by remember { mutableStateOf<List<RecPlaylistEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var showDislikedModal by remember { mutableStateOf(false) }
    var showTasteSettings by remember { mutableStateOf(false) }

    suspend fun generateBatch(): Pair<List<RecSongEntry>, List<RecPlaylistEntry>> {
        val searchers = runtime.pluginManager.getEnabledPlatforms().filter { it.canSearch() }
        if (searchers.isEmpty()) return Pair(emptyList(), emptyList())

        val seedPairs = mutableListOf<Pair<String, String>>()
        if (useLiked) {
            likedSongs.mapNotNull { it.artistText.substringBefore(" /").takeIf(String::isNotBlank) }
                .distinct().forEach { seedPairs.add(it to "红心喜欢") }
        }
        if (usePlaylists) {
            localPlaylists.flatMap { it.songs }
                .mapNotNull { it.artistText.substringBefore(" /").takeIf(String::isNotBlank) }
                .distinct().forEach { seedPairs.add(it to "本地歌单") }
        }
        if (useHistory) {
            history.mapNotNull { it.song.artistText.substringBefore(" /").takeIf(String::isNotBlank) }
                .distinct().forEach { seedPairs.add(it to "最近常听") }
        }
        val seeds = seedPairs.distinctBy { it.first }.shuffled().take(3)
            .ifEmpty { listOf("华语流行" to "精选热门") }

        val mergedSongs = mutableListOf<RecSongEntry>()
        val seenSongs = mutableSetOf<String>()
        val mergedPls = mutableListOf<RecPlaylistEntry>()
        val seenPls = mutableSetOf<String>()

        for ((seed, reason) in seeds) {
            for (p in searchers.take(2)) {
                val foundSongs = runCatching { p.searchSongs(seed, 10) }.getOrDefault(emptyList())
                for (s in foundSongs) {
                    if (s.stableKey !in seenSongs && s.stableKey !in dislikedKeys) {
                        seenSongs.add(s.stableKey)
                        mergedSongs.add(RecSongEntry(s, "$reason · $seed"))
                    }
                }
                val foundPls = runCatching { p.searchPlaylists(seed, 5) }.getOrDefault(emptyList())
                for (pl in foundPls) {
                    val key = "${pl.provider}:${pl.id}"
                    if (pl.id.isNotBlank() && seenPls.add(key)) {
                        mergedPls.add(RecPlaylistEntry(pl, "相似风格 · $seed"))
                    }
                }
            }
        }
        return Pair(mergedSongs.shuffled().take(30), mergedPls.shuffled().take(12))
    }

    fun refresh() {
        loading = true
        scope.launch {
            val (s, p) = generateBatch()
            recSongs = s
            recPlaylists = p
            loading = false
        }
    }

    LaunchedEffect(pluginVersion, useLiked, usePlaylists, useHistory) {
        refresh()
    }

    val visibleSongs = recSongs.filter { it.song.stableKey !in dislikedKeys }
    val rawSongQueue = remember(visibleSongs) { visibleSongs.map { it.song } }

    Box(modifier = Modifier.fillMaxSize().background(palette.canvasBg)) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("为你推荐", color = palette.textPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                if (dislikedKeys.isNotEmpty()) {
                    Text(
                        "已屏蔽 (${dislikedKeys.size})",
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.surfaceElevated)
                            .border(0.5.dp, palette.hairlineStrong, RoundedCornerShape(14.dp))
                            .clickable { showDislikedModal = true }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            if (loading && visibleSongs.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = palette.accent)
                }
            } else if (visibleSongs.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(28.dp)) {
                        Box(
                            modifier = Modifier.size(68.dp).clip(RoundedCornerShape(20.dp)).background(palette.accentSoft).border(0.8.dp, palette.accentBorder, RoundedCornerShape(20.dp)),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Rounded.AutoAwesome, null, tint = palette.accent, modifier = Modifier.size(32.dp)) }
                        Text("暂无推荐内容", color = palette.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text("导入支持搜索的平台插件后，将根据你的喜欢与歌单生成推荐", color = palette.textSecondary, fontSize = 13.sp)
                        Button(
                            onClick = onGoSettings,
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentTextOn),
                            shape = RoundedCornerShape(20.dp)
                        ) { Text("管理插件") }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = (bottomInsetDp + 120).dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(palette.surfaceBg)
                                .border(0.6.dp, palette.hairline, RoundedCornerShape(18.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { showTasteSettings = true },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    val srcText = buildList {
                                        if (useLiked) add("红心")
                                        if (usePlaylists) add("歌单")
                                        if (useHistory) add("常听")
                                    }.joinToString(" · ").ifEmpty { "默认热门" }
                                    Text("参考源：$srcText（推荐漫游已启用）", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    Text("点击管理参考数据源与不感兴趣列表", color = palette.textSecondary, fontSize = 11.sp)
                                }
                                Text("管理 ›", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f).height(38.dp).clip(RoundedCornerShape(12.dp)).background(palette.accent)
                                        .clickable {
                                            runtime.player.playQueue(rawSongQueue, 0) {
                                                generateBatch().first.map { it.song }
                                            }
                                        },
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, null, tint = palette.accentTextOn, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("播放全部 (${visibleSongs.size})", color = palette.accentTextOn, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                }
                                Row(
                                    modifier = Modifier
                                        .weight(1f).height(38.dp).clip(RoundedCornerShape(12.dp)).background(palette.surfaceElevated)
                                        .border(0.6.dp, palette.hairlineStrong, RoundedCornerShape(12.dp))
                                        .clickable { if (!loading) refresh() },
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.Refresh, null, tint = palette.textPrimary, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (loading) "生成中…" else "换一批", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }

                    if (recPlaylists.isNotEmpty()) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp)) {
                                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("为你发现的歌单", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                    Spacer(Modifier.weight(1f))
                                    Text("基于口味相似召回", color = palette.textMuted, fontSize = 11.sp)
                                }
                                LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    items(recPlaylists, key = { "${it.playlist.provider}:${it.playlist.id}" }) { item ->
                                        Column(
                                            modifier = Modifier.width(126.dp).clickable { onOpenDetail(DetailRouteTarget.PlaylistTarget(item.playlist)) },
                                            verticalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            CodaAsyncCover(item.playlist.coverUrl, cornerRadius = 13.dp, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
                                            Text(item.playlist.title, color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp)
                                            Text(item.reason, color = palette.accent, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Row(modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("猜你喜欢", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.weight(1f))
                            Text("共 ${visibleSongs.size} 首", color = palette.textMuted, fontSize = 11.sp)
                        }
                    }

                    itemsIndexed(visibleSongs, key = { i, e -> "${e.song.stableKey}:$i" }) { idx, entry ->
                        CodaSongRow(
                            song = entry.song,
                            isCurrentPlaying = entry.song.stableKey == currentKey,
                            liked = likedSongs.any { it.stableKey == entry.song.stableKey },
                            reasonTag = entry.reason,
                            onClick = {
                                runtime.player.playQueue(rawSongQueue, idx) {
                                    generateBatch().first.map { it.song }
                                }
                            },
                            onToggleLike = { runtime.toggleLike(entry.song) },
                            onAddToPlaylist = { runtime.openPlaylistPicker(entry.song) },
                            trailingExtra = {
                                Icon(
                                    Icons.Rounded.Block,
                                    contentDescription = "不感兴趣",
                                    tint = palette.textMuted,
                                    modifier = Modifier.size(30.dp).clickable { runtime.toggleDislike(entry.song) }.padding(6.dp)
                                )
                            }
                        )
                    }
                }
            }
        }

        if (showTasteSettings) {
            CenteredModalContainer(title = "推荐数据源设置", onDismiss = { showTasteSettings = false }) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TasteToggleRow("参考「我喜欢的音乐」", "基于本地红心歌曲歌手召回", useLiked) { runtime.setTasteUseLiked(it) }
                    TasteToggleRow("参考「本地歌单」", "融合自建本地歌单内的曲风", usePlaylists) { runtime.setTasteUsePlaylists(it) }
                    TasteToggleRow("参考「最近常听」", "结合历史播放偏好动态调整", useHistory) { runtime.setTasteUseHistory(it) }
                    Text(
                        "管理已屏蔽歌曲 (${dislikedKeys.size})",
                        color = palette.accent,
                        fontSize = 13.sp,
                        modifier = Modifier.clickable {
                            showTasteSettings = false
                            showDislikedModal = true
                        }.padding(vertical = 6.dp)
                    )
                }
            }
        }

        if (showDislikedModal) {
            CenteredModalContainer(title = "已屏蔽歌曲 (${dislikedKeys.size})", onDismiss = { showDislikedModal = false }) {
                if (dislikedKeys.isEmpty()) Text("暂无屏蔽记录", color = palette.textMuted, fontSize = 13.sp)
                else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(dislikedKeys.toList()) { key ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(palette.surfaceElevated).padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(key, color = palette.textPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("移除", color = palette.accent, fontSize = 12.sp, modifier = Modifier.clickable {
                                runtime.toggleDislike(Song(id = key.substringAfter(":"), provider = key.substringBefore(":"), title = ""))
                            }.padding(horizontal = 6.dp, vertical = 2.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TasteToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val palette = LocalCodaPalette.current
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = palette.textSecondary, fontSize = 11.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = palette.accent, checkedThumbColor = Color.White)
        )
    }
}
