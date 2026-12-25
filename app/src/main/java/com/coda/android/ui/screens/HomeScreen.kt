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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coda.android.AppRuntime
import com.coda.android.CachedHomePartition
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

private const val HOME_TAB_ALL = "__all__"

@Composable
fun HomeScreen(
    runtime: AppRuntime,
    listState: LazyListState = rememberLazyListState(),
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

    val initialCache = runtime.homeFeedCache[selectedPartition]
    var playlists by remember { mutableStateOf(initialCache?.playlists.orEmpty()) }
    var charts by remember { mutableStateOf(initialCache?.charts.orEmpty()) }
    var albums by remember { mutableStateOf(initialCache?.albums.orEmpty()) }
    var artists by remember { mutableStateOf(initialCache?.artists.orEmpty()) }
    var songs by remember { mutableStateOf(initialCache?.songs.orEmpty()) }
    var categories by remember { mutableStateOf(initialCache?.categories.orEmpty()) }
    var selectedCategory by remember { mutableStateOf(initialCache?.selectedCategory.orEmpty()) }
    var categoryPlaylists by remember { mutableStateOf(initialCache?.categoryPlaylists.orEmpty()) }
    var loading by remember { mutableStateOf(false) }
    var loadingCategory by remember { mutableStateOf(false) }
    var loadJob by remember { mutableStateOf<Job?>(null) }
    var loadGen by remember { mutableIntStateOf(0) }

    fun applyCache(c: CachedHomePartition?) {
        playlists = c?.playlists.orEmpty()
        charts = c?.charts.orEmpty()
        albums = c?.albums.orEmpty()
        artists = c?.artists.orEmpty()
        songs = c?.songs.orEmpty()
        categories = c?.categories.orEmpty()
        selectedCategory = c?.selectedCategory.orEmpty()
        categoryPlaylists = c?.categoryPlaylists.orEmpty()
    }

    fun saveCache(partitionId: String) {
        runtime.homeFeedCache[partitionId] = CachedHomePartition(
            playlists = playlists,
            charts = charts,
            albums = albums,
            artists = artists,
            songs = songs,
            categories = categories,
            selectedCategory = selectedCategory,
            categoryPlaylists = categoryPlaylists,
            pluginVersion = pluginVersion
        )
    }

    fun loadCategory(partitionId: String, cat: String, append: Boolean = false) {
        val p = runtime.pluginManager.getPlatform(partitionId) ?: return
        selectedCategory = cat
        loadingCategory = true
        scope.launch {
            val offset = if (append) categoryPlaylists.size else 0
            val list = runCatching { p.getCategoryPlaylists(cat, 12, offset) }.getOrNull().orEmpty()
            categoryPlaylists = if (append) (categoryPlaylists + list).distinctBy { "${it.provider}:${it.id}" } else list
            saveCache(partitionId)
            loadingCategory = false
        }
    }

    fun loadFeed(partitionId: String, force: Boolean = false) {
        if (partitionId.isEmpty()) return
        val cached = runtime.homeFeedCache[partitionId]
        if (!force && cached != null && cached.pluginVersion == pluginVersion &&
            (cached.playlists.isNotEmpty() || cached.songs.isNotEmpty() || cached.charts.isNotEmpty())
        ) {
            loadJob?.cancel()
            applyCache(cached)
            loading = false
            return
        }
        loadJob?.cancel()
        val gen = ++loadGen
        loading = true
        loadJob = scope.launch {
            if (partitionId == HOME_TAB_ALL) {
                val sem = Semaphore(4)
                val feedJob = async {
                    platforms.map { p ->
                        async {
                            sem.withPermit {
                                withTimeoutOrNull(8_000L) { runCatching { p.getHomeFeed() }.getOrNull() }
                            }
                        }
                    }.awaitAll().filterNotNull()
                }
                val chJob = async {
                    platforms.map { p ->
                        async {
                            sem.withPermit {
                                withTimeoutOrNull(8_000L) { runCatching { p.getToplists() }.getOrNull().orEmpty() }.orEmpty()
                            }
                        }
                    }.awaitAll()
                }
                val alJob = async {
                    platforms.map { p ->
                        async {
                            sem.withPermit {
                                withTimeoutOrNull(8_000L) { runCatching { p.getNewAlbums(10) }.getOrNull().orEmpty() }.orEmpty()
                            }
                        }
                    }.awaitAll()
                }
                val arJob = async {
                    platforms.map { p ->
                        async {
                            sem.withPermit {
                                withTimeoutOrNull(8_000L) { runCatching { p.getTopArtists(10) }.getOrNull().orEmpty() }.orEmpty()
                            }
                        }
                    }.awaitAll()
                }
                // 主推荐歌单/单曲最快回来即刻上屏，不等其他货架！
                val feeds = feedJob.await()
                if (gen != loadGen) return@launch
                playlists = roundRobinPlaylists(feeds.map { it.playlists })
                songs = roundRobinSongs(feeds.map { it.songs })
                categories = emptyList()
                selectedCategory = ""
                categoryPlaylists = emptyList()
                if (playlists.isNotEmpty() || songs.isNotEmpty()) {
                    loading = false
                    saveCache(partitionId)
                }
                val nextCharts = roundRobinPlaylists(chJob.await())
                val nextAlbums = roundRobinAlbums(alJob.await())
                val nextArtists = roundRobinArtists(arJob.await())
                if (gen != loadGen) return@launch
                charts = nextCharts
                albums = nextAlbums
                artists = nextArtists
            } else {
                val p = runtime.pluginManager.getPlatform(partitionId)
                if (p != null) {
                    val feedDef = async { withTimeoutOrNull(8_000L) { runCatching { p.getHomeFeed() }.getOrNull() } }
                    val chDef = async { withTimeoutOrNull(8_000L) { runCatching { p.getToplists() }.getOrNull().orEmpty() }.orEmpty() }
                    val alDef = async { withTimeoutOrNull(8_000L) { runCatching { p.getNewAlbums(12) }.getOrNull().orEmpty() }.orEmpty() }
                    val arDef = async { withTimeoutOrNull(8_000L) { runCatching { p.getTopArtists(12) }.getOrNull().orEmpty() }.orEmpty() }
                    val catDef = async { withTimeoutOrNull(8_000L) { runCatching { p.getExploreCategories() }.getOrNull().orEmpty() }.orEmpty() }
                    val feed = feedDef.await()
                    if (gen != loadGen) return@launch
                    if (feed != null) {
                        playlists = feed.playlists.distinctBy { "${it.provider}:${it.id}" }
                        songs = feed.songs.distinctBy { it.stableKey }
                        loading = false
                    }
                    val nextCharts = chDef.await().distinctBy { "${it.provider}:${it.id}" }
                    val nextAlbums = alDef.await().distinctBy { "${it.provider}:${it.id}" }
                    val nextArtists = arDef.await().distinctBy { "${it.provider}:${it.id}" }
                    val cats = catDef.await()
                    if (gen != loadGen) return@launch
                    charts = nextCharts
                    albums = nextAlbums
                    artists = nextArtists
                    categories = cats
                    loading = false
                    saveCache(partitionId)
                    if (cats.isNotEmpty()) {
                        val firstCat = cats.first()
                        val catPls = withTimeoutOrNull(8_000L) {
                            runCatching { p.getCategoryPlaylists(firstCat, 12, 0) }.getOrNull().orEmpty()
                        }.orEmpty()
                        if (gen != loadGen) return@launch
                        selectedCategory = firstCat
                        categoryPlaylists = catPls
                    } else {
                        selectedCategory = ""
                        categoryPlaylists = emptyList()
                    }
                }
            }
            if (gen != loadGen) return@launch
            saveCache(partitionId)
            loading = false
        }
    }

    fun selectPartition(id: String) {
        selectedPartition = id
        runtime.prefs.savedHomePartition = id
        loadFeed(id, force = false)
    }

    fun startPersonalFm() {
        scope.launch {
            val target = if (selectedPartition == HOME_TAB_ALL) platforms.firstOrNull() else runtime.pluginManager.getPlatform(selectedPartition)
            val fmSongs = runCatching { target?.getPersonalFm() }.getOrNull().orEmpty()
            if (fmSongs.isNotEmpty()) {
                runtime.player.playQueue(fmSongs, 0) {
                    runCatching { target?.getPersonalFm() }.getOrNull().orEmpty()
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

    // 仅在首次进入、切分区或插件版本变化且无有效缓存时才拉网；切导航菜单零刷新！
    LaunchedEffect(selectedPartition, pluginVersion) {
        if (selectedPartition.isNotEmpty()) loadFeed(selectedPartition, force = false)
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
                        .clickable { loadFeed(selectedPartition, force = true) }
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
                itemsIndexed(platforms, key = { idx, p -> "part:${p.sourceId}:$idx" }) { _, p ->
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
                    state = listState,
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
                                itemsIndexed(playlists, key = { idx, pl -> "pl:${pl.provider}:${pl.id}:$idx" }) { _, pl ->
                                    HomePlaylistCard(pl) { onOpenDetail(DetailRouteTarget.PlaylistTarget(pl)) }
                                }
                            }
                        }
                    }

                    if (categories.isNotEmpty() && selectedPartition != HOME_TAB_ALL) {
                        item {
                            HorizontalShelfHeader("分类歌单探索", if (loadingCategory) "加载中…" else "${categoryPlaylists.size} 个")
                            Spacer(Modifier.height(8.dp))
                            LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                itemsIndexed(categories, key = { idx, cat -> "cat:$cat:$idx" }) { _, cat ->
                                    PartitionChip(cat, selectedCategory == cat) { loadCategory(selectedPartition, cat, append = false) }
                                }
                            }
                            if (categoryPlaylists.isNotEmpty()) {
                                Spacer(Modifier.height(10.dp))
                                LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    itemsIndexed(categoryPlaylists, key = { idx, pl -> "cpl:${pl.provider}:${pl.id}:$idx" }) { _, pl ->
                                        HomePlaylistCard(pl) { onOpenDetail(DetailRouteTarget.PlaylistTarget(pl)) }
                                    }
                                    item(key = "cpl_more") {
                                        Box(
                                            modifier = Modifier
                                                .width(96.dp).height(136.dp).clip(RoundedCornerShape(14.dp))
                                                .background(palette.surfaceElevated)
                                                .border(0.6.dp, palette.hairlineStrong, RoundedCornerShape(14.dp))
                                                .clickable(enabled = !loadingCategory) { loadCategory(selectedPartition, selectedCategory, append = true) },
                                            contentAlignment = Alignment.Center
                                        ) { Text(if (loadingCategory) "…" else "更多 ›", color = palette.accent, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
                                    }
                                }
                            }
                        }
                    }

                    if (charts.isNotEmpty()) {
                        item {
                            HorizontalShelfHeader("排行榜", "${charts.size} 个")
                            Spacer(Modifier.height(8.dp))
                            LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                itemsIndexed(charts, key = { idx, pl -> "ch:${pl.provider}:${pl.id}:$idx" }) { _, pl ->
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
                                itemsIndexed(albums, key = { idx, al -> "al:${al.provider}:${al.id}:$idx" }) { _, al ->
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
                                itemsIndexed(artists, key = { idx, ar -> "ar:${ar.provider}:${ar.id}:$idx" }) { _, ar ->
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
                                onPlayNext = {
                                    runtime.player.playNext(song)
                                    runtime.showToast("已加入下一首播放")
                                },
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
