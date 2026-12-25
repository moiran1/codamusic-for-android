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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.coda.android.AppRuntime
import com.coda.android.core.model.DetailRouteTarget
import com.coda.android.core.model.Song
import com.coda.android.ui.components.BioDetailDialog
import com.coda.android.ui.components.CodaSearchBar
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
                        runCatching { p.getPlaylistDetail(target.playlist.id) }.onSuccess { (pl, list) ->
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
                    runCatching { p.getAlbumDetail(target.album.id) }.onSuccess { (al, list) ->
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
                    runCatching { p.getArtistDetail(target.artist.id) }.onSuccess { (ar, list) ->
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

    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF0A0A0F))) {
        if (headerCover.isNotBlank()) {
            AsyncImage(
                model = headerCover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(340.dp).blur(56.dp),
                alpha = 0.42f
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(360.dp)
                    .background(Brush.verticalGradient(listOf(Color(0x440A0A0F), Color(0xFF0A0A0F))))
            )
        }

        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0x33000000))
                        .clickable { onClose() }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Text("返回", color = Color.White, fontSize = 14.sp)
                }
                Spacer(Modifier.weight(1f))
                Text(target.provider, color = Color(0xB8FFFFFF), fontSize = 12.sp)
            }

            if (isWideScreen && target is DetailRouteTarget.ArtistTarget) {
                // 宽屏双栏歌手详情页
                Row(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .width(300.dp)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AsyncImage(
                            model = headerCover,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(200.dp).clip(RoundedCornerShape(24.dp)).background(palette.surfaceElevated)
                        )
                        Text(headerTitle, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        if (headerSubtitle.isNotBlank()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0x1FFFFFFF))
                                    .clickable { showBioDialog = true }
                                    .padding(12.dp)
                            ) {
                                Text(headerSubtitle, color = Color(0xFFD0D0DC), fontSize = 12.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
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
                            Button(
                                onClick = { if (visibleSongs.isNotEmpty()) runtime.player.playQueue(visibleSongs, 0) },
                                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color.White),
                                shape = RoundedCornerShape(17.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp),
                                modifier = Modifier.height(34.dp)
                            ) { Text("播放热门 (${visibleSongs.size})", fontSize = 12.sp) }
                            Spacer(Modifier.weight(1f))
                            CodaSearchBar(
                                text = filterText,
                                placeholder = "筛选热门歌曲",
                                barHeight = 34.dp,
                                darkOverlay = true,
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
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                itemsIndexed(visibleSongs, key = { i, s -> "${s.stableKey}:$i" }) { idx, song ->
                                    SongRowItem(
                                        song = song,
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
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AsyncImage(
                                model = headerCover,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(104.dp).clip(RoundedCornerShape(16.dp)).background(palette.surfaceElevated)
                            )
                            Spacer(Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(headerTitle, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (headerSubtitle.isNotBlank()) {
                                    Text(
                                        headerSubtitle,
                                        color = Color(0xFFB8B8C8),
                                        fontSize = 12.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.clickable { showBioDialog = true }
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { if (visibleSongs.isNotEmpty()) runtime.player.playQueue(visibleSongs, 0) },
                                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color.White),
                                        shape = RoundedCornerShape(17.dp),
                                        contentPadding = PaddingValues(horizontal = 14.dp),
                                        modifier = Modifier.height(34.dp)
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(16.dp))
                                        Text(" 播放全部", fontSize = 12.sp)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .height(34.dp)
                                            .clip(RoundedCornerShape(17.dp))
                                            .background(Color(0x24FFFFFF))
                                            .border(0.5.dp, Color(0x33FFFFFF), RoundedCornerShape(17.dp))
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
                                darkOverlay = true,
                                onTextChange = { filterText = it },
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp)
                            )
                        }
                    }

                    if (loading) {
                        item {
                            Box(modifier = Modifier.fillMaxWidth().padding(36.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = palette.accent)
                            }
                        }
                    } else {
                        itemsIndexed(visibleSongs, key = { i, s -> "${s.stableKey}:$i" }) { idx, song ->
                            SongRowItem(
                                song = song,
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
