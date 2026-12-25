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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MusicNote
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.coda.android.AppRuntime
import com.coda.android.core.model.DetailRouteTarget
import com.coda.android.core.model.Playlist
import com.coda.android.core.model.Song
import com.coda.android.ui.theme.LocalCodaPalette
import kotlinx.coroutines.launch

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
    val platforms = remember(pluginVersion) { runtime.pluginManager.getEnabledPlatforms().filter { it.canHome() } }

    var selectedSourceId by remember(platforms) {
        mutableStateOf(platforms.firstOrNull()?.sourceId ?: "")
    }
    var playlists by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var songs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }

    fun loadFeed(sourceId: String) {
        val p = runtime.pluginManager.getPlatform(sourceId) ?: return
        loading = true
        scope.launch {
            runCatching { p.getHomeFeed() }
                .onSuccess { feed ->
                    playlists = feed.playlists
                    songs = feed.songs
                }
                .onFailure {
                    runtime.showToast("加载发现页失败：${it.message}")
                }
            loading = false
        }
    }

    LaunchedEffect(selectedSourceId, pluginVersion) {
        if (selectedSourceId.isNotEmpty()) loadFeed(selectedSourceId)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvasBg)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("首页", color = palette.textPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            if (selectedSourceId.isNotEmpty()) {
                Text(
                    if (loading) "刷新中…" else "刷新",
                    color = palette.accent,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.surfaceElevated)
                        .border(0.5.dp, palette.hairline, RoundedCornerShape(14.dp))
                        .clickable { loadFeed(selectedSourceId) }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        if (platforms.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(28.dp)
                ) {
                    Icon(Icons.Rounded.MusicNote, null, tint = palette.accent, modifier = Modifier.size(48.dp))
                    Text("尚未激活可用音乐平台", color = palette.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text("请前往「设置 → 插件与自定义音源」导入 .codaplugin 或洛雪音源脚本", color = palette.textSecondary, fontSize = 13.sp)
                    Button(
                        onClick = onGoSettings,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color.White),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Text("去导入插件")
                    }
                }
            }
        } else {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 10.dp)
            ) {
                items(platforms, key = { it.sourceId }) { p ->
                    val selected = p.sourceId == selectedSourceId
                    Text(
                        text = p.displayName,
                        color = if (selected) Color.White else palette.textSecondary,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (selected) palette.accent else palette.surfaceElevated)
                            .clickable { selectedSourceId = p.sourceId }
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    )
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
                    if (playlists.isNotEmpty()) {
                        item {
                            Text(
                                "推荐歌单",
                                color = palette.textPrimary,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 18.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 18.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(playlists, key = { "${it.provider}:${it.id}" }) { pl ->
                                    Column(
                                        modifier = Modifier
                                            .width(142.dp)
                                            .clickable { onOpenDetail(DetailRouteTarget.PlaylistTarget(pl)) },
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        AsyncImage(
                                            model = pl.coverUrl,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(1f)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(palette.surfaceElevated)
                                        )
                                        Text(
                                            pl.title,
                                            color = palette.textPrimary,
                                            fontSize = 13.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (songs.isNotEmpty()) {
                        item {
                            Text(
                                "精选单曲",
                                color = palette.textPrimary,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp)
                            )
                        }
                        itemsIndexed(songs, key = { i, s -> "${s.stableKey}:$i" }) { idx, song ->
                            val liked = likedSongs.any { it.stableKey == song.stableKey }
                            SongRowItem(
                                song = song,
                                liked = liked,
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
fun SongRowItem(
    song: Song,
    liked: Boolean,
    onClick: () -> Unit,
    onToggleLike: () -> Unit,
    onAddToPlaylist: () -> Unit,
    trailingExtra: @Composable (() -> Unit)? = null
) {
    val palette = LocalCodaPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(palette.surfaceBg)
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!song.coverUrl.isNullOrBlank()) {
            AsyncImage(
                model = song.coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.surfaceElevated)
            )
        } else {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.surfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.MusicNote, null, tint = palette.textMuted, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(song.title, color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${song.artistText}${if (song.provider.isNotBlank()) " · ${song.provider}" else ""}",
                color = palette.textSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (trailingExtra != null) trailingExtra()
        Icon(
            imageVector = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            contentDescription = null,
            tint = if (liked) palette.accent else palette.textMuted,
            modifier = Modifier.size(32.dp).clickable { onToggleLike() }.padding(6.dp)
        )
        Icon(
            imageVector = Icons.Rounded.Add,
            contentDescription = null,
            tint = palette.textSecondary,
            modifier = Modifier.size(32.dp).clickable { onAddToPlaylist() }.padding(6.dp)
        )
    }
}
