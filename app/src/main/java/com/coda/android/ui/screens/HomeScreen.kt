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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coda.android.AppRuntime
import com.coda.android.core.model.Album
import com.coda.android.core.model.Artist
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
        val saved = runtime.prefs.savedHomePartition
        val validIds = platforms.map { it.sourceId } + if (platforms.size > 1) listOf(HOME_TAB_ALL) else emptyList()
        mutableStateOf(
            when {
                platforms.isEmpty() -> ""
                saved.isNotEmpty() && saved in validIds -> saved
                platforms.size > 1 -> HOME_TAB_ALL
                else -> platforms.first().sourceId
            }
        )
    }
    var playlists by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var charts by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var albums by remember { mutableStateOf<List<Album>>(emptyList()) }
    var artists by remember { mutableStateOf<List<Artist>>(emptyList()) }
    var songs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }

    fun loadFeed(partitionId: String) {
        if (partitionId.isEmpty()) return
        loading = true
        scope.launch {
            if (partitionId == HOME_TAB_ALL) {
                val feeds = platforms.map { p -> async { runCatching { p.getHomeFeed() }.getOrNull() } }.awaitAll().filterNotNull()
                val chs = platforms.map { p -> async { runCatching { p.getToplists() }.getOrDefault(emptyList()) } }.awaitAll()
                val als = platforms.map { p -> async { runCatching { p.getNewAlbums(10) }.getOrDefault(emptyList()) } }.awaitAll()
                val ars = platforms.map { p -> async { runCatching { p.getTopArtists(10) }.getOrDefault(emptyList()) } }.awaitAll()
                playlists = roundRobinPlaylists(feeds.map { it.playlists })
                songs = roundRobinSongs(feeds.map { it.songs })
                charts = roundRobinPlaylists(chs)
                albums = roundRobinAlbums(als)
                artists = roundRobinArtists(ars)
            } else {
                val p = runtime.pluginManager.getPlatform(partitionId)
                if (p != null) {
                    val feedDef = async { runCatching { p.getHomeFeed() }.getOrNull() }
                    val chDef = async { runCatching { p.getToplists() }.getOrDefault(emptyList()) }
                    val alDef = async { runCatching { p.getNewAlbums(12) }.getOrDefault(emptyList()) }
                    val arDef = async { runCatching { p.getTopArtists(12) }.getOrDefault(emptyList()) }
                    val feed = feedDef.await()
                    if (feed != null) {
                        playlists = feed.playlists
                        songs = feed.songs
                    }
                    charts = chDef.await()
                    albums = alDef.await()
                    artists = arDef.await()
                }
            }
            loading = false
        }
    }

    fun selectPartition(id: String) {
        selectedPartition = id
        runtime.prefs.savedHomePartition = id
    }

    fun startPersonalFm() {
        scope.launch {
            val target = if (selectedPartition == HOME_TAB_ALL) platforms.firstOrNull() else runtime.pluginManager.getPlatform(selectedPartition)
            val fmSongs = if (target != null) runCatching { target.getPersonalFm() }.getOrDefault(emptyList()) else emptyList()
            if (fmSongs.isNotEmpty()) {
                runtime.player.playQueue(fmSongs, 0) {
                    runCatching { target?.getPersonalFm() }.getOrDefault(emptyList())
                }
                runtime.showToast("已开启私人漫游 FM")
            } else if (songs.isNotEmpty()) {
                runtime.player.playQueue(songs.shuffled(), 0)
                runtime.showToast("已开启随心漫游")
            } else {
                runtime.showToast("当前分区暂无可漫游歌曲")
            }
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
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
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
                        modifier = Modifier.size(72.dp).clip(RoundedCornerShape(22.dp)).background(palette.accentSoft).border(0.8.dp, palette.accentBorder, RoundedCornerShape(22.dp)),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Rounded.MusicNote, null, tint = palette.accent, modifier = Modifier.size(34.dp)) }
                    Text("尚未激活可用音乐平台", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("请前往「设置 → 插件与自定义音源」导入 .codaplugin 插件或洛雪音源脚本", color = palette.textSecondary, fontSize = 13.sp)
                    Button(
                        onClick = onGoSettings,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentTextOn),
                        shape = RoundedCornerShape(20.dp),
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 10.dp)
                    ) { Text("去导入插件", fontSize = 14.sp, fontWeight = FontWeight.Medium) }
                }
            }
        } else {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 12.dp)
            ) {
                items(platforms, key = { it.sourceId }) { p ->
                    PartitionChip(p.displayName.ifBlank { platformDisplayLabel(p.sourceId) }, selectedPartition == p.sourceId) {
                        selectPartition(p.sourceId)
                    }
                }
                if (platforms.size > 1) {
                    item(key = HOME_TAB_ALL) {
                        PartitionChip("全部聚合", selectedPartition == HOME_TAB_ALL) { selectPartition(HOME_TAB_ALL) }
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
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f).height(42.dp).clip(RoundedCornerShape(14.dp)).background(palette.accent)
                                    .clickable { startPersonalFm() },
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, null, tint = palette.accentTextOn, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (selectedPartition == HOME_TAB_ALL) "私人漫游 FM" else "${platformDisplayLabel(selectedPartition)} FM",
                                    color = palette.accentTextOn,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .weight(1f).height(42.dp).clip(RoundedCornerShape(14.dp)).background(palette.surfaceElevated)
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
                                Text("播放日推", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }

                    if (playlists.isNotEmpty()) {
                        item {
                            HorizontalShelfHeader("推荐歌单", "${playlists.size} 个")
                            Spacer(Modifier.height(8.dp))
                            LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(playlists, key = { "pl:${it.provider}:${it.id}" }) { pl ->
                                    HomePlaylistCard(pl) { onOpenDetail(DetailRouteTarget.PlaylistTarget(pl)) }
                                }
                            }
                        }
                    }

                    if (charts.isNotEmpty()) {
                        item {
                            HorizontalShelfHeader("排行榜", "${charts.size} 个")
                            Spacer(Modifier.height(8.dp))
                            LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(charts, key = { "ch:${it.provider}:${it.id}" }) { pl ->
                                    HomePlaylistCard(pl) { onOpenDetail(DetailRouteTarget.PlaylistTarget(pl)) }
                                }
                            }
                        }
                    }

                    if (albums.isNotEmpty()) {
                        item {
                            HorizontalShelfHeader("新碟上架", "${albums.size} 张")
                            Spacer(Modifier.height(8.dp))
                            LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(albums, key = { "al:${it.provider}:${it.id}" }) { al ->
                                    Column(
                                        modifier = Modifier.width(128.dp).clickable { onOpenDetail(DetailRouteTarget.AlbumTarget(al)) },
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        CodaAsyncCover(al.coverUrl, cornerRadius = 12.dp, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
                                        Text(al.title, color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(al.artists.joinToString(" / ") { it.name }.ifBlank { "新碟" }, color = palette.textSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }

                    if (artists.isNotEmpty()) {
                        item {
                            HorizontalShelfHeader("热门歌手", "${artists.size} 位")
                            Spacer(Modifier.height(8.dp))
                            LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                items(artists, key = { "ar:${it.provider}:${it.id}" }) { ar ->
                                    Column(
                                        modifier = Modifier.width(78.dp).clickable { onOpenDetail(DetailRouteTarget.ArtistTarget(ar)) },
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        CodaAsyncCover(ar.coverUrl, isCircle = true, modifier = Modifier.size(68.dp))
                                        Text(ar.name, color = palette.textPrimary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                                    }
                                }
                            }
                        }
                    }

                    if (songs.isNotEmpty()) {
                        item { HorizontalShelfHeader("精选单曲", "共 ${songs.size} 首") }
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
private fun HorizontalShelfHeader(title: String, trailing: String) {
    val palette = LocalCodaPalette.current
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        Text(trailing, color = palette.textMuted, fontSize = 11.sp)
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
    Column(modifier = Modifier.width(136.dp).clickable { onClick() }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(modifier = Modifier.fillMaxWidth().aspectRatio(1f)) {
            CodaAsyncCover(playlist.coverUrl, cornerRadius = 14.dp, modifier = Modifier.fillMaxSize())
            if (playlist.provider.isNotBlank()) {
                PlatformTag(playlist.provider, modifier = Modifier.align(Alignment.TopStart).padding(6.dp))
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd).padding(7.dp).size(28.dp).clip(CircleShape)
                    .background(Color(0xA6000000)).border(0.6.dp, Color(0x38FFFFFF), CircleShape),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
        }
        Text(playlist.title, color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private fun roundRobinPlaylists(buckets: List<List<Playlist>>): List<Playlist> {
    val maxLen = buckets.maxOfOrNull { it.size } ?: 0
    val out = mutableListOf<Playlist>()
    val seen = mutableSetOf<String>()
    for (i in 0 until maxLen) {
        for (b in buckets) {
            if (i < b.size && seen.add("${b[i].provider}:${b[i].id}")) out.add(b[i])
        }
    }
    return out
}

private fun roundRobinAlbums(buckets: List<List<Album>>): List<Album> {
    val maxLen = buckets.maxOfOrNull { it.size } ?: 0
    val out = mutableListOf<Album>()
    val seen = mutableSetOf<String>()
    for (i in 0 until maxLen) {
        for (b in buckets) {
            if (i < b.size && seen.add("${b[i].provider}:${b[i].id}")) out.add(b[i])
        }
    }
    return out
}

private fun roundRobinArtists(buckets: List<List<Artist>>): List<Artist> {
    val maxLen = buckets.maxOfOrNull { it.size } ?: 0
    val out = mutableListOf<Artist>()
    val seen = mutableSetOf<String>()
    for (i in 0 until maxLen) {
        for (b in buckets) {
            if (i < b.size && seen.add("${b[i].provider}:${b[i].id}")) out.add(b[i])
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
            if (i < b.size && seen.add(b[i].stableKey)) out.add(b[i])
        }
    }
    return out
}
