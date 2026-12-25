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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.PlayArrow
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
    onClose: () -> Unit
) {
    val palette = LocalCodaPalette.current
    val likedSongs by runtime.likedSongs.collectAsState()
    val localPlaylists by runtime.localPlaylists.collectAsState()
    val playerUi by runtime.player.uiState.collectAsState()
    val currentKey = playerUi.currentSong?.stableKey

    var songs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var headerTitle by remember { mutableStateOf(target.title) }
    var headerSubtitle by remember { mutableStateOf(target.subtitle) }
    var headerCover by remember { mutableStateOf(target.coverUrl ?: "") }
    var loading by remember { mutableStateOf(false) }
    var filterText by remember { mutableStateOf("") }
    var showBioDialog by remember { mutableStateOf(false) }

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
                }
                loading = false
            }
        }
    }

    val visibleSongs = remember(songs, filterText) {
        val q = filterText.trim().lowercase()
        if (q.isEmpty()) songs
        else songs.filter {
            it.title.lowercase().contains(q) || it.artistText.lowercase().contains(q)
        }
    }

    BackHandler {
        if (showBioDialog) showBioDialog = false else onClose()
    }

    val bgBase = palette.canvasBg

    Box(modifier = Modifier.fillMaxSize().background(bgBase)) {
        // 全版本 Android / 卓易通 100% 兼容取色渐变 Hero 背景
        CoverHeroGradientBackground(
            coverUrl = headerCover,
            accent = palette.accent,
            fallbackBg = bgBase,
            modifier = Modifier.fillMaxWidth().height(340.dp)
        )

        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            // 顶部导航返回胶囊
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0x38000000))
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
            }

            if (isWideScreen && target is DetailRouteTarget.ArtistTarget) {
                // 宽屏双栏歌手页（1:1 对齐鸿蒙截图 4）
                Row(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .width(300.dp)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 24.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CodaAsyncCover(
                            url = headerCover,
                            cornerRadius = 24.dp,
                            modifier = Modifier
                                .size(204.dp)
                                .shadow(24.dp, RoundedCornerShape(24.dp), ambientColor = Color.Black, spotColor = Color.Black)
                        )
                        Text(headerTitle, color = palette.textPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Text("${platformDisplayLabel(target.provider)} · ${songs.size} 首热门歌曲", color = palette.textSecondary, fontSize = 12.sp)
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
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(palette.surfaceElevated)
                                    .border(0.6.dp, palette.hairlineStrong, RoundedCornerShape(18.dp))
                                    .clickable {
                                        if (visibleSongs.isNotEmpty()) runtime.player.playQueue(visibleSongs, Random.nextInt(visibleSongs.size))
                                    },
                                contentAlignment = Alignment.Center
                            ) { Icon(Icons.Rounded.Shuffle, null, tint = palette.textPrimary, modifier = Modifier.size(16.dp)) }
                        }
                        if (headerSubtitle.isNotBlank()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(palette.surfaceBg.copy(alpha = 0.85f))
                                    .border(0.5.dp, palette.hairline, RoundedCornerShape(14.dp))
                                    .clickable { showBioDialog = true }
                                    .padding(12.dp)
                            ) {
                                Text(headerSubtitle, color = palette.textSecondary, fontSize = 12.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                if (headerSubtitle.length > 48) {
                                    Text("查看完整简介 ›", color = palette.accent, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                                }
                            }
                        }
                    }

                    Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("热门歌曲 (${visibleSongs.size})", color = palette.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.weight(1f))
                            CodaSearchBar(
                                text = filterText,
                                placeholder = "筛选热门歌曲",
                                barHeight = 34.dp,
                                onTextChange = { filterText = it },
                                modifier = Modifier.width(200.dp)
                            )
                        }
                        if (loading) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = palette.accent)
                            }
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(bottom = (bottomInsetDp + 120).dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                itemsIndexed(visibleSongs, key = { i, s -> "${s.stableKey}:$i" }) { idx, song ->
                                    CodaSongRow(
                                        song = song,
                                        indexNumber = idx + 1,
                                        isCurrentPlaying = song.stableKey == currentKey,
                                        liked = likedSongs.any { it.stableKey == song.stableKey },
                                        onClick = { runtime.player.playQueue(visibleSongs, idx) },
                                        onToggleLike = { runtime.toggleLike(song) },
                                        onAddToPlaylist = { runtime.openPlaylistPicker(song) }
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = (bottomInsetDp + 120).dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CodaAsyncCover(
                                url = headerCover,
                                cornerRadius = 18.dp,
                                modifier = Modifier
                                    .size(114.dp)
                                    .shadow(20.dp, RoundedCornerShape(18.dp), ambientColor = Color.Black, spotColor = Color.Black)
                            )
                            Spacer(Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(headerTitle, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (headerSubtitle.isNotBlank()) {
                                    Text(
                                        headerSubtitle,
                                        color = Color(0xCCFFFFFF),
                                        fontSize = 12.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.clickable { showBioDialog = true }
                                    )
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
                                            .height(34.dp)
                                            .clip(RoundedCornerShape(17.dp))
                                            .background(Color(0x28FFFFFF))
                                            .border(0.6.dp, Color(0x38FFFFFF), RoundedCornerShape(17.dp))
                                            .clickable {
                                                if (visibleSongs.isNotEmpty()) {
                                                    runtime.player.playQueue(visibleSongs, Random.nextInt(visibleSongs.size))
                                                }
                                            }
                                            .padding(horizontal = 12.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.Shuffle, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }

                    if (songs.size > 4) {
                        item {
                            CodaSearchBar(
                                text = filterText,
                                placeholder = "在当前列表中筛选歌曲 / 歌手",
                                barHeight = 34.dp,
                                onTextChange = { filterText = it },
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp)
                            )
                        }
                    }

                    if (loading) {
                        item {
                            Box(modifier = Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = palette.accent)
                            }
                        }
                    } else {
                        itemsIndexed(visibleSongs, key = { i, s -> "${s.stableKey}:$i" }) { idx, song ->
                            CodaSongRow(
                                song = song,
                                indexNumber = idx + 1,
                                isCurrentPlaying = song.stableKey == currentKey,
                                liked = likedSongs.any { it.stableKey == song.stableKey },
                                onClick = { runtime.player.playQueue(visibleSongs, idx) },
                                onToggleLike = { runtime.toggleLike(song) },
                                onAddToPlaylist = { runtime.openPlaylistPicker(song) }
                            )
                        }
                    }
                }
            }
        }

        if (showBioDialog) {
            BioDetailDialog(title = headerTitle, bio = headerSubtitle, onDismiss = { showBioDialog = false })
        }
    }
}
