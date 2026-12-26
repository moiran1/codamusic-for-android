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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Link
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
import com.coda.android.core.app.ShareLinkParser
import com.coda.android.core.app.ShareResourceKind
import com.coda.android.core.model.Album
import com.coda.android.core.model.Artist
import com.coda.android.core.model.DetailRouteTarget
import com.coda.android.core.model.Playlist
import com.coda.android.core.model.Song
import com.coda.android.ui.components.CodaAsyncCover
import com.coda.android.ui.components.CodaSearchBar
import com.coda.android.ui.components.CodaSongRow
import com.coda.android.ui.components.PlatformTag
import com.coda.android.ui.theme.LocalCodaPalette
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

private val SEARCH_TABS = listOf("歌曲", "歌单", "专辑", "歌手")

@Composable
fun SearchScreen(
    runtime: AppRuntime,
    bottomInsetDp: Int,
    onOpenDetail: (DetailRouteTarget) -> Unit
) {
    val palette = LocalCodaPalette.current
    val scope = rememberCoroutineScope()
    val likedSongs by runtime.likedSongs.collectAsState()
    val pluginVersion by runtime.pluginManager.version.collectAsState()
    val playerUi by runtime.player.uiState.collectAsState()
    val currentKey = playerUi.currentSong?.stableKey
    val searchers = remember(pluginVersion) { runtime.pluginManager.getEnabledPlatforms().filter { it.canSearch() } }

    var keyword by remember { mutableStateOf("") }
    var activeTab by remember { mutableIntStateOf(0) }
    var filterProvider by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var pageOffset by remember { mutableIntStateOf(0) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var searchGen by remember { mutableIntStateOf(0) }
    var songs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var playlists by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var albums by remember { mutableStateOf<List<Album>>(emptyList()) }
    var artists by remember { mutableStateOf<List<Artist>>(emptyList()) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var history by remember { mutableStateOf(runtime.prefs.searchHistory) }

    val detectedShare = remember(keyword) { ShareLinkParser.parseMusicShareUrl(keyword) }
    val hasShortUrl = remember(keyword) { ShareLinkParser.extractUrlsFromShareText(keyword).any { ShareLinkParser.isKnownShortMusicUrl(it) } }

    // 防抖搜索联想
    LaunchedEffect(keyword, searchers) {
        val q = keyword.trim()
        if (q.length < 2 || detectedShare != null || hasShortUrl || searchers.isEmpty()) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        delay(280L)
        val first = searchers.first()
        suggestions = runCatching { first.searchSuggest(q) }.getOrNull().orEmpty()
    }

    fun openShareLink(raw: String) {
        scope.launch {
            val parsed = runtime.resolveShareUrl(raw)
            if (parsed == null) {
                runtime.showToast("未识别到支持的音乐链接")
                return@launch
            }
            when (parsed.kind) {
                ShareResourceKind.PLAYLIST -> onOpenDetail(DetailRouteTarget.PlaylistTarget(Playlist(parsed.id, parsed.provider, "分享歌单")))
                ShareResourceKind.ALBUM -> onOpenDetail(DetailRouteTarget.AlbumTarget(Album(parsed.id, parsed.provider, "分享专辑")))
                ShareResourceKind.ARTIST -> onOpenDetail(DetailRouteTarget.ArtistTarget(Artist(parsed.id, parsed.provider, "分享歌手")))
                ShareResourceKind.SONG -> {
                    runtime.player.playQueue(listOf(Song(parsed.id, parsed.provider, "分享歌曲")), 0)
                    runtime.showToast("正在解析分享歌曲...")
                }
            }
        }
    }

    fun runSearch(query: String = keyword, append: Boolean = false) {
        val q = query.trim()
        if (q.isEmpty()) return
        if (!append && (detectedShare != null || hasShortUrl)) {
            openShareLink(q)
            return
        }
        keyword = q
        suggestions = emptyList()
        if (!append) {
            val nextHist = (listOf(q) + history.filterNot { it == q }).take(16)
            history = nextHist
            runtime.prefs.searchHistory = nextHist
            pageOffset = 0
        }
        if (searchers.isEmpty()) {
            runtime.showToast("请先在设置中导入支持搜索的插件")
            return
        }
        if (append) loadingMore = true else searching = true
        val offset = if (append) pageOffset else 0
        if (!append) {
            searchJob?.cancel()
        }
        val gen = ++searchGen
        searchJob = scope.launch {
            val sem = Semaphore(4)
            if (!append) {
                when (activeTab) {
                    0 -> songs = emptyList()
                    1 -> playlists = emptyList()
                    2 -> albums = emptyList()
                    else -> artists = emptyList()
                }
            }
            val pending = java.util.concurrent.atomic.AtomicInteger(searchers.size)
            searchers.forEach { p ->
                launch {
                    sem.withPermit {
                        when (activeTab) {
                            0 -> {
                                val res = withTimeoutOrNull(5_000L) {
                                    runCatching { p.searchSongs(q, 20, offset) }.getOrNull().orEmpty()
                                }.orEmpty()
                                if (gen == searchGen && res.isNotEmpty()) {
                                    songs = (songs + res).distinctBy { it.stableKey }
                                    searching = false
                                }
                            }
                            1 -> {
                                val res = withTimeoutOrNull(5_000L) {
                                    runCatching { p.searchPlaylists(q, 12, offset) }.getOrNull().orEmpty()
                                }.orEmpty()
                                if (gen == searchGen && res.isNotEmpty()) {
                                    playlists = (playlists + res).distinctBy { "${it.provider}:${it.id}" }
                                    searching = false
                                }
                            }
                            2 -> {
                                val res = withTimeoutOrNull(5_000L) {
                                    runCatching { p.searchAlbums(q, 12, offset) }.getOrNull().orEmpty()
                                }.orEmpty()
                                if (gen == searchGen && res.isNotEmpty()) {
                                    albums = (albums + res).distinctBy { "${it.provider}:${it.id}" }
                                    searching = false
                                }
                            }
                            else -> {
                                val res = withTimeoutOrNull(5_000L) {
                                    runCatching { p.searchArtists(q, 12, offset) }.getOrNull().orEmpty()
                                }.orEmpty()
                                if (gen == searchGen && res.isNotEmpty()) {
                                    artists = (artists + res).distinctBy { "${it.provider}:${it.id}" }
                                    searching = false
                                }
                            }
                        }
                    }
                    if (gen == searchGen && pending.decrementAndGet() == 0) {
                        searching = false
                        loadingMore = false
                        pageOffset = offset + if (activeTab == 0) 20 else 12
                    }
                }
            }
        }
    }

    val visibleSongs = remember(songs, filterProvider) {
        if (filterProvider.isEmpty()) songs else songs.filter { it.provider == filterProvider }
    }
    val visiblePlaylists = remember(playlists, filterProvider) {
        if (filterProvider.isEmpty()) playlists else playlists.filter { it.provider == filterProvider }
    }
    val visibleAlbums = remember(albums, filterProvider) {
        if (filterProvider.isEmpty()) albums else albums.filter { it.provider == filterProvider }
    }
    val visibleArtists = remember(artists, filterProvider) {
        if (filterProvider.isEmpty()) artists else artists.filter { it.provider == filterProvider }
    }

    Column(
        modifier = Modifier.fillMaxSize().background(palette.canvasBg).statusBarsPadding()
    ) {
        Text(
            "聚合搜索",
            color = palette.textPrimary,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CodaSearchBar(
                text = keyword,
                placeholder = "搜索歌曲/歌手，或粘贴分享链接直达",
                barHeight = 42.dp,
                onTextChange = { keyword = it },
                onSubmit = { runSearch() },
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = { runSearch() },
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentTextOn),
                shape = RoundedCornerShape(21.dp),
                contentPadding = PaddingValues(horizontal = 18.dp),
                modifier = Modifier.height(42.dp)
            ) {
                Text(if (searching) "…" else "搜索", fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }

        // 识别到音乐分享链接直达横幅
        if (detectedShare != null || hasShortUrl) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.accentSoft)
                    .border(0.7.dp, palette.accentBorder, RoundedCornerShape(14.dp))
                    .clickable { openShareLink(keyword) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Link, null, tint = palette.accent, modifier = Modifier.size(18.dp))
                Text(
                    detectedShare?.let { "识别到 ${it.displayLabel} · 点击直达" } ?: "识别到音乐短链 · 点击解析打开",
                    color = palette.accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text("打开 ›", color = palette.accent, fontSize = 12.sp)
            }
        }

        // 搜索联想词
        if (suggestions.isNotEmpty() && !searching) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(suggestions, key = { idx, s -> "sug:$s:$idx" }) { _, s ->
                    Text(
                        s,
                        color = palette.textPrimary,
                        fontSize = 11.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.surfaceElevated)
                            .border(0.5.dp, palette.hairline, RoundedCornerShape(12.dp))
                            .clickable { runSearch(s) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SEARCH_TABS.forEachIndexed { idx, label ->
                val selected = activeTab == idx
                Text(
                    label,
                    color = if (selected) palette.accent else palette.textSecondary,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (selected) palette.accentSoft else Color.Transparent)
                        .border(if (selected) 0.6.dp else 0.dp, if (selected) palette.accentBorder else Color.Transparent, RoundedCornerShape(14.dp))
                        .clickable {
                            activeTab = idx
                            if (keyword.isNotBlank()) runSearch()
                        }
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }

        if (searchers.size > 1 && (songs.isNotEmpty() || playlists.isNotEmpty() || albums.isNotEmpty() || artists.isNotEmpty())) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                item(key = "flt_all") {
                    FilterPill("全部平台", filterProvider.isEmpty()) { filterProvider = "" }
                }
                itemsIndexed(searchers, key = { idx, p -> "flt:${p.sourceId}:$idx" }) { _, p ->
                    val cnt = when (activeTab) {
                        0 -> songs.count { it.provider == p.sourceId }
                        1 -> playlists.count { it.provider == p.sourceId }
                        2 -> albums.count { it.provider == p.sourceId }
                        else -> artists.count { it.provider == p.sourceId }
                    }
                    FilterPill("${p.displayName} ($cnt)", filterProvider == p.sourceId) { filterProvider = p.sourceId }
                }
            }
        }

        if (keyword.isBlank() && history.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("搜索历史", color = palette.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.weight(1f))
                Text(
                    "清空",
                    color = palette.textMuted,
                    fontSize = 11.sp,
                    modifier = Modifier.clickable {
                        history = emptyList()
                        runtime.prefs.searchHistory = emptyList()
                    }
                )
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 10.dp)
            ) {
                itemsIndexed(history, key = { idx, h -> "hist:$h:$idx" }) { _, h ->
                    Text(
                        h,
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.surfaceElevated)
                            .border(0.5.dp, palette.hairline, RoundedCornerShape(14.dp))
                            .clickable { runSearch(h) }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        if (searching) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = palette.accent)
            }
        } else {
            val currentCount = when (activeTab) {
                0 -> visibleSongs.size
                1 -> visiblePlaylists.size
                2 -> visibleAlbums.size
                else -> visibleArtists.size
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = (bottomInsetDp + 120).dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                when (activeTab) {
                    0 -> itemsIndexed(visibleSongs, key = { i, s -> "${s.stableKey}:$i" }) { idx, song ->
                        CodaSongRow(
                            song = song,
                            isCurrentPlaying = song.stableKey == currentKey,
                            liked = likedSongs.any { it.stableKey == song.stableKey },
                            onClick = { runtime.player.playQueue(visibleSongs, idx) },
                            onPlayNext = {
                                runtime.player.playNext(song)
                                runtime.showToast("已加入下一首播放")
                            },
                            onToggleLike = { runtime.toggleLike(song) },
                            onAddToPlaylist = { runtime.openPlaylistPicker(song) }
                        )
                    }
                    1 -> itemsIndexed(visiblePlaylists, key = { idx, pl -> "sp:${pl.provider}:${pl.id}:$idx" }) { _, pl ->
                        EntityResultRow(pl.coverUrl, pl.title, pl.provider, "${pl.trackCount ?: 0} 首曲目", false) {
                            onOpenDetail(DetailRouteTarget.PlaylistTarget(pl))
                        }
                    }
                    2 -> itemsIndexed(visibleAlbums, key = { idx, al -> "sa:${al.provider}:${al.id}:$idx" }) { _, al ->
                        EntityResultRow(al.coverUrl, al.title, al.provider, al.artists.joinToString(" / ") { it.name }.ifBlank { "专辑" }, false) {
                            onOpenDetail(DetailRouteTarget.AlbumTarget(al))
                        }
                    }
                    else -> itemsIndexed(visibleArtists, key = { idx, ar -> "sar:${ar.provider}:${ar.id}:$idx" }) { _, ar ->
                        EntityResultRow(ar.coverUrl, ar.name, ar.provider, "歌手主页", true) {
                            onOpenDetail(DetailRouteTarget.ArtistTarget(ar))
                        }
                    }
                }
                if (currentCount >= 10 && keyword.isNotBlank()) {
                    item(key = "load_more") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 10.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.surfaceElevated)
                                .clickable(enabled = !loadingMore) { runSearch(keyword, append = true) }
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(if (loadingMore) "正在加载更多..." else "加载更多结果", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalCodaPalette.current
    Text(
        text = label,
        color = if (selected) palette.accentTextOn else palette.textSecondary,
        fontSize = 11.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) palette.accent else palette.surfaceElevated)
            .border(if (selected) 0.dp else 0.5.dp, if (selected) Color.Transparent else palette.hairline, RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 4.dp)
    )
}

@Composable
private fun EntityResultRow(
    coverUrl: String?,
    title: String,
    provider: String,
    subtitle: String,
    circle: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalCodaPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(palette.surfaceBg)
            .border(0.5.dp, palette.hairline, RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CodaAsyncCover(
            url = coverUrl,
            cornerRadius = 10.dp,
            isCircle = circle,
            modifier = Modifier.size(48.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (provider.isNotBlank()) PlatformTag(provider)
                Text(subtitle, color = palette.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = palette.textMuted, modifier = Modifier.size(18.dp))
    }
}

private fun <T> roundRobinMerge(buckets: List<List<T>>): List<T> {
    val maxLen = buckets.maxOfOrNull { it.size } ?: 0
    val out = mutableListOf<T>()
    for (i in 0 until maxLen) {
        for (b in buckets) {
            if (i < b.size) out.add(b[i])
        }
    }
    return out
}
