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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coda.android.AppRuntime
import com.coda.android.CachedForYouPlaylist
import com.coda.android.CachedForYouSong
import com.coda.android.CachedForYouState
import com.coda.android.core.app.formatTasteSummary
import com.coda.android.core.app.isItemSelected
import com.coda.android.core.app.isSongOwnedOrDisliked
import com.coda.android.core.app.songSignature
import com.coda.android.core.model.DetailRouteTarget
import com.coda.android.core.model.Song
import com.coda.android.ui.components.CodaAsyncCover
import com.coda.android.ui.components.CodaSongRow
import com.coda.android.ui.components.DislikedSongsModal
import com.coda.android.ui.components.TasteSettingsModal
import com.coda.android.ui.theme.LocalCodaPalette
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

@Composable
fun ForYouScreen(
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
    val localPlaylists by runtime.localPlaylists.collectAsState()
    val dislikedEntries by runtime.dislikedEntries.collectAsState()
    val playStats by runtime.playStats.collectAsState()
    val tasteCfg by runtime.tastePreference.collectAsState()
    val playerUi by runtime.player.uiState.collectAsState()
    val currentKey = playerUi.currentSong?.stableKey

    var recSongs by remember { mutableStateOf(runtime.forYouCache.songs) }
    var recPlaylists by remember { mutableStateOf(runtime.forYouCache.playlists) }
    var loading by remember { mutableStateOf(false) }
    var showDislikedModal by remember { mutableStateOf(false) }
    var showTasteSettings by remember { mutableStateOf(false) }
    var refreshJob by remember { mutableStateOf<Job?>(null) }
    var refreshGen by remember { mutableIntStateOf(0) }

    val loadedKey = remember(pluginVersion, tasteCfg) { "$pluginVersion:${tasteCfg.hashCode()}" }

    suspend fun generateBatch(
        onPartial: ((List<CachedForYouSong>, List<CachedForYouPlaylist>) -> Unit)? = null
    ): Pair<List<CachedForYouSong>, List<CachedForYouPlaylist>> = coroutineScope {
        val allSearchers = runtime.pluginManager.getEnabledPlatforms().filter { it.canSearch() }
        val recallSearchers = allSearchers.filter {
            isItemSelected(tasteCfg.recallPlatformMode, tasteCfg.selectedRecallPlatformIds, it.sourceId)
        }
        if (recallSearchers.isEmpty()) return@coroutineScope Pair(emptyList(), emptyList())

        val loggedInIds = runtime.accounts.value.map { it.provider }.toSet()
        val seedPairs = mutableListOf<Pair<String, String>>()
        val ownedKeys = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val ownedSigs = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

        fun addOwned(s: Song) {
            ownedKeys.add(s.stableKey)
            val sig = songSignature(s)
            if (sig.isNotEmpty()) ownedSigs.add(sig)
        }

        // 本地红心参考 / 去重
        if (tasteCfg.includeLocalLiked) {
            likedSongs.mapNotNull { it.artistText.substringBefore(" /").takeIf(String::isNotBlank) }
                .distinct().forEach { seedPairs.add(it to "本地红心") }
        }
        if (tasteCfg.dedupLocalLiked) likedSongs.forEach(::addOwned)

        // 本地歌单逐个参考 / 去重
        localPlaylists.forEach { pl ->
            if (isItemSelected(tasteCfg.localPlaylistSeedMode, tasteCfg.selectedLocalSeedPlaylistIds, pl.id)) {
                pl.songs.mapNotNull { it.artistText.substringBefore(" /").takeIf(String::isNotBlank) }
                    .distinct().forEach { seedPairs.add(it to "歌单 · ${pl.title}") }
            }
            if (isItemSelected(tasteCfg.localPlaylistDedupMode, tasteCfg.selectedLocalDedupPlaylistIds, pl.id)) {
                pl.songs.forEach(::addOwned)
            }
        }

        // 仅并发查询已登录平台的红心/歌单（7s 超时），绝不扫未登录平台拖死推荐页
        val authedSearchers = allSearchers.filter { it.sourceId in loggedInIds }
        if ((tasteCfg.includePlatformLiked || tasteCfg.dedupPlatformLiked) && authedSearchers.isNotEmpty()) {
            val likedBuckets = authedSearchers.filter { it.hasMember("library@1", "getLikedSongs") }.map { p ->
                async {
                    withTimeoutOrNull(7_000L) { runCatching { p.getLikedSongs() }.getOrNull().orEmpty() }.orEmpty()
                }
            }.awaitAll()
            likedBuckets.flatten().forEach { s ->
                if (tasteCfg.includePlatformLiked) {
                    s.artistText.substringBefore(" /").takeIf(String::isNotBlank)?.let { seedPairs.add(it to "平台红心") }
                }
                if (tasteCfg.dedupPlatformLiked) addOwned(s)
            }
        }

        if ((tasteCfg.platformPlaylistSeedMode != "none" || tasteCfg.platformPlaylistDedupMode != "none") && authedSearchers.isNotEmpty()) {
            val semAuth = Semaphore(3)
            val plResults = authedSearchers.filter { it.hasMember("library@1", "getUserPlaylists") }.map { p ->
                async {
                    semAuth.withPermit {
                        val pls = withTimeoutOrNull(7_000L) { runCatching { p.getUserPlaylists() }.getOrNull().orEmpty() }.orEmpty()
                        pls.take(6).map { pl ->
                            async {
                                val key = "${pl.provider.ifBlank { p.sourceId }}:${pl.id}"
                                val wantSeed = isItemSelected(tasteCfg.platformPlaylistSeedMode, tasteCfg.selectedPlatformSeedPlaylistKeys, key)
                                val wantDedup = isItemSelected(tasteCfg.platformPlaylistDedupMode, tasteCfg.selectedPlatformDedupPlaylistKeys, key)
                                if (!wantSeed && !wantDedup) return@async Triple(pl.title, emptyList<Song>(), false to false)
                                val tracks = withTimeoutOrNull(7_000L) { runCatching { p.getPlaylistDetail(pl).second }.getOrNull().orEmpty() }.orEmpty()
                                Triple(pl.title, tracks, wantSeed to wantDedup)
                            }
                        }.awaitAll()
                    }
                }
            }.awaitAll().flatten()
            for ((title, tracks, flags) in plResults) {
                val (wantSeed, wantDedup) = flags
                if (wantSeed) {
                    tracks.mapNotNull { it.artistText.substringBefore(" /").takeIf(String::isNotBlank) }
                        .distinct().forEach { seedPairs.add(it to "平台歌单 · $title") }
                }
                if (wantDedup) tracks.forEach(::addOwned)
            }
        }

        // 融合本地听歌统计
        if (tasteCfg.useListeningStats) {
            playStats.sortedByDescending { it.playCount }.take(10)
                .mapNotNull { it.artist.substringBefore(" /").takeIf(String::isNotBlank) }
                .distinct().forEach { seedPairs.add(it to "常听统计") }
        }

        val seeds = seedPairs.distinctBy { it.first }.shuffled().take(4)
            .ifEmpty { listOf("华语流行" to "精选热门") }

        // 轮转配对（消除 种子 × 平台 笛卡尔积爆炸），并发度 4 + 4.5s 短超时 + 增量首批先上屏
        val pairsPerSeed = minOf(3, recallSearchers.size)
        val songTasks = mutableListOf<Triple<com.coda.android.core.plugins.ScriptPlatform, String, String>>()
        seeds.forEachIndexed { sIdx, (seed, reason) ->
            for (k in 0 until pairsPerSeed) {
                val plat = recallSearchers[(sIdx * pairsPerSeed + k) % recallSearchers.size]
                songTasks.add(Triple(plat, seed, reason))
            }
        }

        val mergedSongs = java.util.Collections.synchronizedList(mutableListOf<CachedForYouSong>())
        val seenSongs = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val seenSigs = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val mergedPls = java.util.Collections.synchronizedList(mutableListOf<CachedForYouPlaylist>())
        val seenPls = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val sem = Semaphore(4)
        var partialEmitted = false

        val sJobs = songTasks.map { (p, seed, reason) ->
            async {
                sem.withPermit {
                    val found = withTimeoutOrNull(7_000L) {
                        runCatching { p.searchSongs(seed, 12) }.getOrNull().orEmpty()
                    }.orEmpty()
                    var addedAny = false
                    for (s in found) {
                        if (isSongOwnedOrDisliked(s, ownedKeys, ownedSigs, dislikedEntries)) continue
                        val sig = songSignature(s)
                        if (!seenSongs.add(s.stableKey)) continue
                        if (sig.isNotEmpty() && !seenSigs.add(sig)) continue
                        mergedSongs.add(CachedForYouSong(s, "$reason · $seed"))
                        addedAny = true
                    }
                    if (addedAny && onPartial != null && (!partialEmitted || mergedSongs.size % 8 == 0)) {
                        partialEmitted = true
                        val snapSongs = synchronized(mergedSongs) { mergedSongs.toList().take(36) }
                        val snapPls = synchronized(mergedPls) { mergedPls.toList().take(12) }
                        onPartial(snapSongs, snapPls)
                    }
                }
            }
        }
        val pJobs = seeds.take(minOf(4, recallSearchers.size)).mapIndexed { idx, (seed, _) ->
            val p = recallSearchers[idx % recallSearchers.size]
            async {
                sem.withPermit {
                    val foundPls = withTimeoutOrNull(7_000L) {
                        runCatching { p.searchPlaylists(seed, 4) }.getOrNull().orEmpty()
                    }.orEmpty()
                    for (pl in foundPls) {
                        val key = "${pl.provider}:${pl.id}"
                        if (pl.id.isNotBlank() && seenPls.add(key)) {
                            mergedPls.add(CachedForYouPlaylist(pl, "相似风格 · $seed"))
                        }
                    }
                }
            }
        }
        (sJobs + pJobs).awaitAll()
        Pair(mergedSongs.toList().shuffled().take(36), mergedPls.toList().shuffled().take(12))
    }

    fun refresh(force: Boolean = true) {
        if (!force && runtime.forYouCache.loadedKey == loadedKey && runtime.forYouCache.songs.isNotEmpty()) {
            refreshJob?.cancel()
            recSongs = runtime.forYouCache.songs
            recPlaylists = runtime.forYouCache.playlists
            loading = false
            return
        }
        refreshJob?.cancel()
        val gen = ++refreshGen
        loading = true
        refreshJob = scope.launch {
            val (s, p) = generateBatch { partSongs, partPls ->
                if (gen == refreshGen && partSongs.isNotEmpty()) {
                    recSongs = partSongs
                    recPlaylists = partPls
                    loading = false
                }
            }
            if (gen != refreshGen) return@launch
            recSongs = s
            recPlaylists = p
            runtime.forYouCache = CachedForYouState(s, p, loadedKey)
            loading = false
        }
    }

    // 切导航菜单零刷新：仅首次无缓存、插件变化或推荐设置改变时才重新生成
    LaunchedEffect(loadedKey) {
        refresh(force = false)
    }

    val visibleSongs = remember(recSongs, dislikedEntries) {
        recSongs.filterNot { isSongOwnedOrDisliked(it.song, emptySet(), emptySet(), dislikedEntries) }
    }
    val rawSongQueue = remember(visibleSongs) { visibleSongs.map { it.song } }
    val allRecallIds = remember(pluginVersion) {
        runtime.pluginManager.getEnabledPlatforms().filter { it.canSearch() }.map { it.sourceId }
    }
    val summaryText = formatTasteSummary(tasteCfg, localPlaylists.map { it.id }, emptyList(), allRecallIds)

    Box(modifier = Modifier.fillMaxSize().background(palette.canvasBg)) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("为你推荐", color = palette.textPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                if (dislikedEntries.isNotEmpty()) {
                    Text(
                        "已屏蔽 (${dislikedEntries.size})",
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
                        Text("导入支持搜索的平台插件，或在「推荐设置」检查召回平台勾选", color = palette.textSecondary, fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { showTasteSettings = true },
                                colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated, contentColor = palette.accent),
                                shape = RoundedCornerShape(20.dp)
                            ) { Text("推荐筛选") }
                            Button(
                                onClick = onGoSettings,
                                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentTextOn),
                                shape = RoundedCornerShape(20.dp)
                            ) { Text("管理插件") }
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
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
                                    Text(summaryText, color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                                    Text("已开启跨平台已收藏去重与推荐漫游续播 · 点击精细配置", color = palette.textSecondary, fontSize = 11.sp)
                                }
                                Text("筛选 ›", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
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
                                        .clickable { if (!loading) refresh(force = true) },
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
                                    itemsIndexed(recPlaylists, key = { idx, item -> "rp:${item.playlist.provider}:${item.playlist.id}:$idx" }) { _, item ->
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
                            onPlayNext = {
                                runtime.player.playNext(entry.song)
                                runtime.showToast("已加入下一首播放")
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
            TasteSettingsModal(
                runtime = runtime,
                onOpenDisliked = { showDislikedModal = true },
                onDismiss = { showTasteSettings = false }
            )
        }

        if (showDislikedModal) {
            DislikedSongsModal(
                entries = dislikedEntries,
                onRemove = { runtime.removeDislikedByKey(it) },
                onClearAll = { runtime.clearDisliked() },
                onDismiss = { showDislikedModal = false }
            )
        }
    }
}
