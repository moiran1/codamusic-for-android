package com.coda.android.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Shuffle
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coda.android.AppRuntime
import com.coda.android.core.model.Album
import com.coda.android.core.model.Artist
import com.coda.android.core.model.DetailRouteTarget
import com.coda.android.core.model.Song
import com.coda.android.ui.components.BioDetailDialog
import com.coda.android.ui.components.CodaAsyncCover
import com.coda.android.ui.components.CodaSearchBar
import com.coda.android.ui.components.CodaSongRow
import com.coda.android.ui.components.CoverHeroGradientBackground
import com.coda.android.ui.components.PlatformTag
import com.coda.android.ui.components.platformDisplayLabel
import com.coda.android.ui.theme.LocalCodaPalette
import kotlin.random.Random

@Composable
fun DetailScreen(
    target: DetailRouteTarget,
    runtime: AppRuntime,
    isWideScreen: Boolean,
    bottomInsetDp: Int,
    onOpenDetail: (DetailRouteTarget) -> Unit = {},
    onClose: () -> Unit
) {
    val palette = LocalCodaPalette.current
    val likedSongs by runtime.likedSongs.collectAsState()
    val localPlaylists by runtime.localPlaylists.collectAsState()
    val playerUi by runtime.player.uiState.collectAsState()
    val currentKey = playerUi.currentSong?.stableKey

    var songs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var artistAlbums by remember { mutableStateOf<List<Album>>(emptyList()) }
    var similarArtists by remember { mutableStateOf<List<Artist>>(emptyList()) }
    var artistTab by remember { mutableIntStateOf(0) } // 0: 音乐 | 1: 专辑 | 2: 相似歌手

    var headerTitle by remember { mutableStateOf(target.title) }
    var headerSubtitle by remember { mutableStateOf(target.subtitle) }
    var headerCover by remember { mutableStateOf(target.coverUrl ?: "") }
    var loading by remember { mutableStateOf(false) }
    var filterText by remember { mutableStateOf("") }
    var showBioDialog by remember { mutableStateOf(false) }

    // 批量多选模式（悬浮条抬升在 MiniPlayerBar 上方，绝不遮挡！）
    var selectMode by remember { mutableStateOf(false) }
    var selectedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }

    val targetKey = remember(target) {
        when (target) {
            is DetailRouteTarget.PlaylistTarget -> "pl:${target.provider}:${target.playlist.id}"
            is DetailRouteTarget.AlbumTarget -> "al:${target.provider}:${target.album.id}"
            is DetailRouteTarget.ArtistTarget -> "ar:${target.provider}:${target.artist.id}"
            is DetailRouteTarget.LikedTarget -> "lk:${target.provider}:${target.title}"
        }
    }

    LaunchedEffect(targetKey) {
        filterText = ""
        selectMode = false
        selectedKeys = emptySet()
        artistTab = 0
        headerTitle = target.title
        headerSubtitle = target.subtitle
        headerCover = target.coverUrl ?: ""
        when (target) {
            is DetailRouteTarget.LikedTarget -> songs = target.presetSongs
            is DetailRouteTarget.PlaylistTarget -> {
                if (target.provider == "local") {
                    songs = localPlaylists.firstOrNull { it.id == target.playlist.id }?.songs ?: emptyList()
                } else {
                    loading = true
                    val p = runtime.pluginManager.getPlatform(target.provider)
                    if (p != null) {
                        runCatching { p.getPlaylistDetail(target.playlist) }.onSuccess { (pl, list) ->
                            if (pl != null) {
                                headerTitle = pl.title
                                headerSubtitle = pl.description.ifBlank { headerSubtitle }
                                headerCover = pl.coverUrl ?: headerCover
                            }
                            songs = list
                        }
                    }
                    loading = false
                }
            }
            is DetailRouteTarget.AlbumTarget -> {
                loading = true
                val p = runtime.pluginManager.getPlatform(target.provider)
                if (p != null) {
                    runCatching { p.getAlbumDetail(target.album) }.onSuccess { (al, list) ->
                        if (al != null) {
                            headerTitle = al.title
                            headerSubtitle = al.description.ifBlank { headerSubtitle }
                            headerCover = al.coverUrl ?: headerCover
                        }
                        songs = list
                    }
                }
                loading = false
            }
            is DetailRouteTarget.ArtistTarget -> {
                loading = true
                val p = runtime.pluginManager.getPlatform(target.provider)
                if (p != null) {
                    runCatching { p.getArtistDetail(target.artist) }.onSuccess { (ar, list) ->
                        if (ar != null) {
                            headerTitle = ar.name
                            headerSubtitle = ar.description.ifBlank { headerSubtitle }
                            headerCover = ar.coverUrl ?: headerCover
                        }
                        songs = list
                    }
                    artistAlbums = runCatching { p.getArtistAlbums(target.artist, 20) }.getOrDefault(emptyList())
                    similarArtists = runCatching { p.getSimilarArtists(target.artist) }.getOrDefault(emptyList())
                }
                loading = false
            }
        }
    }

    val visibleSongs = remember(songs, filterText) {
        val q = filterText.trim().lowercase()
        if (q.isEmpty()) songs else songs.filter { it.title.lowercase().contains(q) || it.artistText.lowercase().contains(q) }
    }

    fun toggleSelectSong(key: String) {
        selectedKeys = if (key in selectedKeys) selectedKeys - key else selectedKeys + key
    }

    BackHandler {
        when {
            showBioDialog -> showBioDialog = false
            selectMode -> {
                selectMode = false
                selectedKeys = emptySet()
            }
            else -> onClose()
        }
    }

    val bgBase = palette.canvasBg

    Box(modifier = Modifier.fillMaxSize().background(bgBase)) {
        CoverHeroGradientBackground(
            coverUrl = headerCover,
            accent = palette.accent,
            fallbackBg = bgBase,
            modifier = Modifier.fillMaxWidth().height(340.dp)
        )

        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            // 顶部导航返回 + 多选开关
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp)).background(Color(0x38000000))
                        .border(0.6.dp, Color(0x2EFFFFFF), RoundedCornerShape(16.dp))
                        .clickable { onClose() }
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Text("返回", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
                Spacer(Modifier.weight(1f))
                PlatformTag(target.provider)
                if (songs.isNotEmpty()) {
                    if (selectMode) {
                        Text(
                            if (selectedKeys.size == visibleSongs.size) "取消全选" else "全选",
                            color = Color.White,
                            fontSize = 12.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp)).background(Color(0x38000000))
                                .clickable {
                                    selectedKeys = if (selectedKeys.size == visibleSongs.size) emptySet()
                                    else visibleSongs.map { it.stableKey }.toSet()
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                    Text(
                        if (selectMode) "完成" else "多选",
                        color = if (selectMode) palette.accentTextOn else Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selectMode) palette.accent else Color(0x38000000))
                            .clickable {
                                selectMode = !selectMode
                                if (!selectMode) selectedKeys = emptySet()
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            if (isWideScreen && target is DetailRouteTarget.ArtistTarget) {
                Row(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .width(300.dp).fillMaxHeight().verticalScroll(rememberScrollState())
                            .padding(horizontal = 24.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CodaAsyncCover(headerCover, cornerRadius = 24.dp, modifier = Modifier.size(204.dp).shadow(24.dp, RoundedCornerShape(24.dp)))
                        Text(headerTitle, color = palette.textPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Text("${platformDisplayLabel(target.provider)} · ${songs.size} 首歌 · ${artistAlbums.size} 专辑", color = palette.textSecondary, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { if (visibleSongs.isNotEmpty()) runtime.player.playQueue(visibleSongs, 0) },
                                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentTextOn),
                                shape = RoundedCornerShape(18.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                modifier = Modifier.height(36.dp)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(16.dp))
                                Text(" 播放热门", fontSize = 13.sp)
                            }
                            Box(
                                modifier = Modifier
                                    .size(36.dp).clip(RoundedCornerShape(18.dp)).background(palette.surfaceElevated)
                                    .border(0.6.dp, palette.hairlineStrong, RoundedCornerShape(18.dp))
                                    .clickable { if (visibleSongs.isNotEmpty()) runtime.player.playQueue(visibleSongs, Random.nextInt(visibleSongs.size)) },
                                contentAlignment = Alignment.Center
                            ) { Icon(Icons.Rounded.Shuffle, null, tint = palette.textPrimary, modifier = Modifier.size(16.dp)) }
                        }
                        if (headerSubtitle.isNotBlank()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                    .background(palette.surfaceBg.copy(alpha = 0.85f)).border(0.5.dp, palette.hairline, RoundedCornerShape(14.dp))
                                    .clickable { showBioDialog = true }.padding(12.dp)
                            ) {
                                Text(headerSubtitle, color = palette.textSecondary, fontSize = 12.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                if (headerSubtitle.length > 48) Text("查看完整简介 ›", color = palette.accent, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                    }

                    Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("音乐 (${visibleSongs.size})", "专辑 (${artistAlbums.size})", "相似歌手 (${similarArtists.size})").forEachIndexed { idx, lbl ->
                                val active = artistTab == idx
                                Text(
                                    lbl,
                                    color = if (active) palette.accent else palette.textSecondary,
                                    fontSize = 13.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (active) palette.accentSoft else Color.Transparent)
                                        .clickable { artistTab = idx }
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            if (artistTab == 0) {
                                CodaSearchBar(filterText, "筛选歌曲", { filterText = it }, barHeight = 34.dp, modifier = Modifier.width(170.dp))
                            }
                        }
                        when (artistTab) {
                            0 -> {
                                if (loading) Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = palette.accent) }
                                else LazyColumn(contentPadding = PaddingValues(bottom = (bottomInsetDp + if (selectMode) 170 else 120).dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    itemsIndexed(visibleSongs, key = { i, s -> "${s.stableKey}:$i" }) { idx, song ->
                                        val isSel = song.stableKey in selectedKeys
                                        CodaSongRow(
                                            song = song,
                                            indexNumber = if (selectMode) null else idx + 1,
                                            isCurrentPlaying = song.stableKey == currentKey,
                                            liked = likedSongs.any { it.stableKey == song.stableKey },
                                            onClick = { if (selectMode) toggleSelectSong(song.stableKey) else runtime.player.playQueue(visibleSongs, idx) },
                                            onToggleLike = { runtime.toggleLike(song) },
                                            onAddToPlaylist = { runtime.openPlaylistPicker(song) },
                                            trailingExtra = if (selectMode) {
                                                { Icon(if (isSel) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null, tint = if (isSel) palette.accent else palette.textMuted, modifier = Modifier.size(22.dp)) }
                                            } else null
                                        )
                                    }
                                }
                            }
                            1 -> LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(artistAlbums, key = { "${it.provider}:${it.id}" }) { al ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(palette.surfaceBg).clickable { onOpenDetail(DetailRouteTarget.AlbumTarget(al)) }.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        CodaAsyncCover(al.coverUrl, cornerRadius = 10.dp, modifier = Modifier.size(48.dp))
                                        Spacer(Modifier.width(12.dp))
                                        Column {
                                            Text(al.title, color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                            Text(al.publishTime ?: "专辑", color = palette.textSecondary, fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                            else -> LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(similarArtists, key = { "${it.provider}:${it.id}" }) { ar ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(palette.surfaceBg).clickable { onOpenDetail(DetailRouteTarget.ArtistTarget(ar)) }.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        CodaAsyncCover(ar.coverUrl, isCircle = true, modifier = Modifier.size(48.dp))
                                        Spacer(Modifier.width(12.dp))
                                        Text(ar.name, color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = (bottomInsetDp + if (selectMode) 170 else 120).dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    item {
                        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            CodaAsyncCover(headerCover, cornerRadius = 18.dp, modifier = Modifier.size(114.dp).shadow(20.dp, RoundedCornerShape(18.dp)))
                            Spacer(Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(headerTitle, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (headerSubtitle.isNotBlank()) {
                                    Text(headerSubtitle, color = Color(0xCCFFFFFF), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable { showBioDialog = true })
                                }
                                Text("${songs.size} 首曲目", color = Color(0xAAFFFFFF), fontSize = 11.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { if (visibleSongs.isNotEmpty()) runtime.player.playQueue(visibleSongs, 0) },
                                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentTextOn),
                                        shape = RoundedCornerShape(17.dp),
                                        contentPadding = PaddingValues(horizontal = 14.dp),
                                        modifier = Modifier.height(34.dp)
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(16.dp))
                                        Text(" 播放全部", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .height(34.dp).clip(RoundedCornerShape(17.dp)).background(Color(0x28FFFFFF))
                                            .border(0.6.dp, Color(0x38FFFFFF), RoundedCornerShape(17.dp))
                                            .clickable { if (visibleSongs.isNotEmpty()) runtime.player.playQueue(visibleSongs, Random.nextInt(visibleSongs.size)) }
                                            .padding(horizontal = 12.dp),
                                        contentAlignment = Alignment.Center
                                    ) { Icon(Icons.Rounded.Shuffle, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
                                }
                            }
                        }
                    }

                    if (songs.size > 4) {
                        item {
                            CodaSearchBar(filterText, "在当前列表中筛选歌曲 / 歌手", { filterText = it }, barHeight = 34.dp, modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp))
                        }
                    }

                    if (loading) {
                        item { Box(modifier = Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = palette.accent) } }
                    } else {
                        itemsIndexed(visibleSongs, key = { i, s -> "${s.stableKey}:$i" }) { idx, song ->
                            val isSel = song.stableKey in selectedKeys
                            CodaSongRow(
                                song = song,
                                indexNumber = if (selectMode) null else idx + 1,
                                isCurrentPlaying = song.stableKey == currentKey,
                                liked = likedSongs.any { it.stableKey == song.stableKey },
                                onClick = { if (selectMode) toggleSelectSong(song.stableKey) else runtime.player.playQueue(visibleSongs, idx) },
                                onToggleLike = { runtime.toggleLike(song) },
                                onAddToPlaylist = { runtime.openPlaylistPicker(song) },
                                trailingExtra = if (selectMode) {
                                    { Icon(if (isSel) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null, tint = if (isSel) palette.accent else palette.textMuted, modifier = Modifier.size(22.dp)) }
                                } else null
                            )
                        }
                    }
                }
            }
        }

        // 多选悬浮操作栏（严格抬升到 MiniPlayerBar 上方 92dp，绝不遮挡！）
        if (selectMode && selectedKeys.isNotEmpty()) {
            val chosen = visibleSongs.filter { it.stableKey in selectedKeys }
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = (bottomInsetDp + 90).dp, start = 18.dp, end = 18.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(palette.modalBg)
                    .border(0.8.dp, palette.accentBorder, RoundedCornerShape(20.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("播放 (${chosen.size})", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable {
                    runtime.player.playQueue(chosen, 0)
                    selectMode = false
                    selectedKeys = emptySet()
                }.padding(6.dp))
                Text("喜欢", color = palette.textPrimary, fontSize = 12.sp, modifier = Modifier.clickable {
                    chosen.forEach { if (!runtime.isLiked(it)) runtime.toggleLike(it) }
                    selectMode = false
                    selectedKeys = emptySet()
                }.padding(6.dp))
                Text("下载", color = palette.textPrimary, fontSize = 12.sp, modifier = Modifier.clickable {
                    chosen.forEach { runtime.downloadSong(it) }
                    selectMode = false
                    selectedKeys = emptySet()
                }.padding(6.dp))
            }
        }

        if (showBioDialog) {
            BioDetailDialog(title = headerTitle, bio = headerSubtitle, onDismiss = { showBioDialog = false })
        }
    }
}
