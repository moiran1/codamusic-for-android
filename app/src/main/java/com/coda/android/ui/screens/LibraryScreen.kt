package com.coda.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import com.coda.android.core.model.Album
import com.coda.android.core.model.Artist
import com.coda.android.core.model.DetailRouteTarget
import com.coda.android.core.model.Playlist
import com.coda.android.ui.components.CenteredModalContainer
import com.coda.android.ui.components.CodaAsyncCover
import com.coda.android.ui.components.CodaInputBox
import com.coda.android.ui.components.CodaSearchBar
import com.coda.android.ui.components.CodaSongRow
import com.coda.android.ui.components.platformDisplayLabel
import com.coda.android.ui.theme.LocalCodaPalette

@Composable
fun LibraryScreen(
    runtime: AppRuntime,
    bottomInsetDp: Int,
    onSubPageChange: (Boolean) -> Unit,
    onOpenDetail: (DetailRouteTarget) -> Unit,
    onOpenStats: () -> Unit,
    onOpenSettings: () -> Unit = {}
) {
    val palette = LocalCodaPalette.current
    val likedSongs by runtime.likedSongs.collectAsState()
    val localPlaylists by runtime.localPlaylists.collectAsState()
    val history by runtime.playHistory.collectAsState()
    val stats by runtime.playStats.collectAsState()
    val downloads by runtime.downloadedTracks.collectAsState()
    val accounts by runtime.accounts.collectAsState()
    val pluginVersion by runtime.pluginManager.version.collectAsState()
    val animEnabled by runtime.transitionAnimEnabled.collectAsState()
    val playerUi by runtime.player.uiState.collectAsState()
    val currentKey = playerUi.currentSong?.stableKey

    var activeSection by remember { mutableStateOf("none") }
    var filterText by remember { mutableStateOf("") }
    var showCreateDialog by remember { mutableStateOf(false) }
    var newPlName by remember { mutableStateOf("") }

    var platformPlaylists by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var platformAlbums by remember { mutableStateOf<List<Album>>(emptyList()) }
    var followedArtists by remember { mutableStateOf<List<Artist>>(emptyList()) }

    LaunchedEffect(pluginVersion, accounts.size) {
        val pls = mutableListOf<Playlist>()
        val als = mutableListOf<Album>()
        val ars = mutableListOf<Artist>()
        for (p in runtime.pluginManager.getEnabledPlatforms()) {
            runCatching { p.getUserPlaylists() }.onSuccess { pls.addAll(it) }
            runCatching { p.getUserAlbums() }.onSuccess { als.addAll(it) }
            runCatching { p.getFollowedArtists() }.onSuccess { ars.addAll(it) }
        }
        platformPlaylists = pls
        platformAlbums = als
        followedArtists = ars
    }

    fun setSection(sec: String) {
        activeSection = sec
        filterText = ""
        onSubPageChange(sec != "none")
    }

    BackHandler(enabled = showCreateDialog || activeSection != "none") {
        if (showCreateDialog) showCreateDialog = false else setSection("none")
    }

    Box(modifier = Modifier.fillMaxSize().background(palette.canvasBg)) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("音乐库", color = palette.textPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text(
                    "+ 新建歌单",
                    color = palette.accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.accentSoft)
                        .border(0.6.dp, palette.accentBorder, RoundedCornerShape(14.dp))
                        .clickable {
                            newPlName = ""
                            showCreateDialog = true
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = (bottomInsetDp + 120).dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 6 宫格快捷入口（对齐鸿蒙截图 5）
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            ShortcutTile(Icons.Rounded.History, "最近播放", "${history.size} 首", Modifier.weight(1f)) { setSection("history") }
                            ShortcutTile(Icons.Rounded.DownloadDone, "已下载", "${downloads.size} 首", Modifier.weight(1f)) { setSection("downloads") }
                            ShortcutTile(Icons.Rounded.Album, "收藏专辑", "${platformAlbums.size} 张", Modifier.weight(1f)) { setSection("albums") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            ShortcutTile(Icons.Rounded.Person, "关注歌手", "${followedArtists.size} 位", Modifier.weight(1f)) { setSection("artists") }
                            ShortcutTile(Icons.Rounded.BarChart, "听歌统计", "${stats.sumOf { it.playCount }} 次", Modifier.weight(1f)) { onOpenStats() }
                            ShortcutTile(Icons.Rounded.Settings, "平台账号", "${accounts.size} 个", Modifier.weight(1f)) { onOpenSettings() }
                        }
                    }
                }

                // 我喜欢的音乐（本地）
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(Brush.horizontalGradient(colors = listOf(palette.accent.copy(alpha = 0.22f), palette.surfaceBg)))
                            .border(0.6.dp, palette.accentBorder, RoundedCornerShape(18.dp))
                            .clickable {
                                onOpenDetail(
                                    DetailRouteTarget.LikedTarget(
                                        provider = "local",
                                        title = "我喜欢的音乐（本地）",
                                        subtitle = "跨平台本地收藏，无需登录",
                                        coverUrl = likedSongs.firstOrNull()?.coverUrl,
                                        presetSongs = likedSongs
                                    )
                                )
                            }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.size(54.dp).clip(RoundedCornerShape(14.dp)).background(palette.accent),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Rounded.Favorite, null, tint = palette.accentTextOn, modifier = Modifier.size(26.dp)) }
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("我喜欢的音乐（本地）", color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text("${likedSongs.size} 首跨平台红心收藏", color = palette.textSecondary, fontSize = 12.sp)
                        }
                        Box(
                            modifier = Modifier
                                .size(36.dp).clip(CircleShape).background(palette.accent)
                                .clickable { if (likedSongs.isNotEmpty()) runtime.player.playQueue(likedSongs, 0) },
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Rounded.PlayArrow, null, tint = palette.accentTextOn, modifier = Modifier.size(20.dp)) }
                    }
                }

                item {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                        Text("本地歌单", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(8.dp))
                        Text("${localPlaylists.size}", color = palette.textMuted, fontSize = 13.sp)
                    }
                }
                if (localPlaylists.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(palette.surfaceBg).border(0.5.dp, palette.hairline, RoundedCornerShape(16.dp)).padding(vertical = 22.dp, horizontal = 18.dp),
                            contentAlignment = Alignment.Center
                        ) { Text("暂无本地歌单，点击右上角「+ 新建歌单」创建", color = palette.textSecondary, fontSize = 13.sp) }
                    }
                } else {
                    items(localPlaylists, key = { it.id }) { pl ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(palette.surfaceBg)
                                .border(0.5.dp, palette.hairline, RoundedCornerShape(15.dp))
                                .clickable {
                                    onOpenDetail(
                                        DetailRouteTarget.PlaylistTarget(
                                            Playlist(pl.id, "local", pl.title, pl.description, pl.songs.firstOrNull()?.coverUrl, pl.songs.size, "本地歌单", true)
                                        )
                                    )
                                }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CodaAsyncCover(pl.songs.firstOrNull()?.coverUrl, cornerRadius = 11.dp, modifier = Modifier.size(48.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(pl.title, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                Text("${pl.songs.size} 首 · 本地歌单", color = palette.textSecondary, fontSize = 12.sp)
                            }
                            Text("删除", color = palette.danger, fontSize = 12.sp, modifier = Modifier.clickable { runtime.deleteLocalPlaylist(pl.id) }.padding(8.dp))
                        }
                    }
                }

                if (platformPlaylists.isNotEmpty()) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                            Text("平台歌单", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(8.dp))
                            Text("${platformPlaylists.size}", color = palette.textMuted, fontSize = 13.sp)
                        }
                    }
                    items(platformPlaylists, key = { "pp:${it.provider}:${it.id}" }) { pl ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(palette.surfaceBg)
                                .border(0.5.dp, palette.hairline, RoundedCornerShape(15.dp))
                                .clickable { onOpenDetail(DetailRouteTarget.PlaylistTarget(pl)) }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CodaAsyncCover(pl.coverUrl, cornerRadius = 11.dp, modifier = Modifier.size(48.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(pl.title, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${platformDisplayLabel(pl.provider)} · ${pl.trackCount ?: 0} 首", color = palette.textSecondary, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        // 上层：100% 不透明二级子页叠层（工具栏与 CodaSearchBar 固定顶部）
        AnimatedVisibility(
            visible = activeSection != "none",
            enter = if (animEnabled) slideInHorizontally(tween(220)) { it } else slideInHorizontally(tween(0)) { 0 },
            exit = if (animEnabled) slideOutHorizontally(tween(200)) { it } else slideOutHorizontally(tween(0)) { 0 }
        ) {
            Column(modifier = Modifier.fillMaxSize().background(palette.canvasBg).statusBarsPadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.clickable { setSection("none") }.padding(end = 8.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, null, tint = palette.accent)
                        Text("音乐库", color = palette.accent, fontSize = 15.sp)
                    }
                    Text(
                        when (activeSection) {
                            "history" -> "最近播放 (${history.size})"
                            "downloads" -> "已下载 (${downloads.size})"
                            "albums" -> "收藏专辑 (${platformAlbums.size})"
                            else -> "关注歌手 (${followedArtists.size})"
                        },
                        color = palette.textPrimary,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    if (activeSection == "history" && history.isNotEmpty()) {
                        Text("清空", color = palette.danger, fontSize = 12.sp, modifier = Modifier.clickable { runtime.clearHistory() }.padding(horizontal = 8.dp, vertical = 4.dp))
                    }
                }

                when (activeSection) {
                    "history" -> {
                        val filtered = remember(history, filterText) {
                            val q = filterText.trim().lowercase()
                            if (q.isEmpty()) history else history.filter { it.song.title.lowercase().contains(q) || it.song.artistText.lowercase().contains(q) }
                        }
                        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (filtered.isNotEmpty()) {
                                Button(
                                    onClick = { runtime.player.playQueue(filtered.map { it.song }, 0) },
                                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentTextOn),
                                    shape = RoundedCornerShape(17.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp),
                                    modifier = Modifier.height(34.dp)
                                ) { Text("播放全部", fontSize = 12.sp) }
                            }
                            CodaSearchBar(filterText, "筛选歌曲 / 歌手", { filterText = it }, barHeight = 34.dp, modifier = Modifier.weight(1f))
                        }
                        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = (bottomInsetDp + 120).dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            itemsIndexed(filtered, key = { i, h -> "${h.song.stableKey}:$i" }) { idx, entry ->
                                CodaSongRow(
                                    song = entry.song,
                                    isCurrentPlaying = entry.song.stableKey == currentKey,
                                    liked = likedSongs.any { it.stableKey == entry.song.stableKey },
                                    onClick = { runtime.player.playQueue(filtered.map { it.song }, idx) },
                                    onToggleLike = { runtime.toggleLike(entry.song) },
                                    onAddToPlaylist = { runtime.openPlaylistPicker(entry.song) }
                                )
                            }
                        }
                    }

                    "downloads" -> {
                        val filtered = remember(downloads, filterText) {
                            val q = filterText.trim().lowercase()
                            if (q.isEmpty()) downloads else downloads.filter { it.song.title.lowercase().contains(q) || it.song.artistText.lowercase().contains(q) }
                        }
                        val totalMb = downloads.sumOf { it.sizeBytes } / (1024f * 1024f)
                        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (filtered.isNotEmpty()) {
                                Button(
                                    onClick = { runtime.player.playQueue(filtered.map { it.song }, 0) },
                                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentTextOn),
                                    shape = RoundedCornerShape(17.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp),
                                    modifier = Modifier.height(34.dp)
                                ) { Text("播放全部", fontSize = 12.sp) }
                            }
                            CodaSearchBar(filterText, "筛选离线歌曲", { filterText = it }, barHeight = 34.dp, modifier = Modifier.weight(1f))
                        }
                        Text(
                            "离线空间：${String.format("%.1f", totalMb)} MB（播放已下载歌曲零流量）",
                            color = palette.textSecondary,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp)
                        )
                        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 6.dp, bottom = (bottomInsetDp + 120).dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            itemsIndexed(filtered, key = { _, d -> d.song.stableKey }) { idx, d ->
                                CodaSongRow(
                                    song = d.song,
                                    isCurrentPlaying = d.song.stableKey == currentKey,
                                    liked = likedSongs.any { it.stableKey == d.song.stableKey },
                                    reasonTag = "${d.quality} · ${String.format("%.1f", d.sizeBytes / (1024f * 1024f))} MB",
                                    onClick = { runtime.player.playQueue(filtered.map { it.song }, idx) },
                                    onToggleLike = { runtime.toggleLike(d.song) },
                                    onAddToPlaylist = { runtime.openPlaylistPicker(d.song) },
                                    trailingExtra = {
                                        Icon(Icons.Rounded.DeleteOutline, "删除", tint = palette.danger, modifier = Modifier.size(30.dp).clickable { runtime.deleteDownloadedTrack(d.song.stableKey) }.padding(6.dp))
                                    }
                                )
                            }
                        }
                    }

                    "albums" -> {
                        LazyColumn(contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (platformAlbums.isEmpty()) item { Text("暂无收藏专辑（需在「平台账号管理」登录后获取）", color = palette.textMuted, fontSize = 13.sp) }
                            else items(platformAlbums, key = { "${it.provider}:${it.id}" }) { al ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(palette.surfaceBg).clickable { onOpenDetail(DetailRouteTarget.AlbumTarget(al)) }.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    CodaAsyncCover(al.coverUrl, cornerRadius = 10.dp, modifier = Modifier.size(48.dp))
                                    Spacer(Modifier.width(12.dp))
                                    Column {
                                        Text(al.title, color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                        Text("${platformDisplayLabel(al.provider)} · ${al.artists.joinToString(" / ") { it.name }}", color = palette.textSecondary, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        LazyColumn(contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (followedArtists.isEmpty()) item { Text("暂无关注歌手（需在「平台账号管理」登录后获取）", color = palette.textMuted, fontSize = 13.sp) }
                            else items(followedArtists, key = { "${it.provider}:${it.id}" }) { ar ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(palette.surfaceBg).clickable { onOpenDetail(DetailRouteTarget.ArtistTarget(ar)) }.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    CodaAsyncCover(ar.coverUrl, isCircle = true, modifier = Modifier.size(48.dp))
                                    Spacer(Modifier.width(12.dp))
                                    Column {
                                        Text(ar.name, color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                        Text(platformDisplayLabel(ar.provider), color = palette.textSecondary, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showCreateDialog) {
            CenteredModalContainer(title = "新建本地歌单", onDismiss = { showCreateDialog = false }) {
                CodaInputBox(newPlName, { newPlName = it }, "输入歌单名称")
                Button(
                    onClick = {
                        if (newPlName.isNotBlank()) {
                            runtime.createLocalPlaylist(newPlName)
                            showCreateDialog = false
                            runtime.showToast("已创建本地歌单")
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentTextOn),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("创建", fontWeight = FontWeight.Medium) }
            }
        }
    }
}

@Composable
private fun ShortcutTile(icon: ImageVector, title: String, subtitle: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val palette = LocalCodaPalette.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(palette.surfaceBg)
            .border(0.6.dp, palette.hairline, RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Box(modifier = Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background(palette.accentSoft), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = palette.accent, modifier = Modifier.size(15.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(subtitle, color = palette.textSecondary, fontSize = 10.sp, maxLines = 1)
        }
    }
}
