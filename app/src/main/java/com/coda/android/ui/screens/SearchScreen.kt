package com.coda.android.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.coda.android.AppRuntime
import com.coda.android.core.model.Album
import com.coda.android.core.model.Artist
import com.coda.android.core.model.DetailRouteTarget
import com.coda.android.core.model.Playlist
import com.coda.android.core.model.Song
import com.coda.android.ui.components.CodaSearchBar
import com.coda.android.ui.theme.LocalCodaPalette
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch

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
    val searchers = remember(pluginVersion) { runtime.pluginManager.getEnabledPlatforms().filter { it.canSearch() } }

    var keyword by remember { mutableStateOf("") }
    var activeTab by remember { mutableIntStateOf(0) }
    var searching by remember { mutableStateOf(false) }
    var songs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var playlists by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var albums by remember { mutableStateOf<List<Album>>(emptyList()) }
    var artists by remember { mutableStateOf<List<Artist>>(emptyList()) }
    var history by remember { mutableStateOf(runtime.prefs.searchHistory) }

    fun runSearch(query: String = keyword) {
        val q = query.trim()
        if (q.isEmpty()) return
        keyword = q
        val nextHist = (listOf(q) + history.filterNot { it == q }).take(16)
        history = nextHist
        runtime.prefs.searchHistory = nextHist

        if (searchers.isEmpty()) {
            runtime.showToast("请先在设置中导入支持搜索的插件")
            return
        }
        searching = true
        scope.launch {
            when (activeTab) {
                0 -> {
                    val buckets = searchers.map { p -> async { runCatching { p.searchSongs(q, 20) }.getOrDefault(emptyList()) } }.awaitAll()
                    songs = roundRobinMerge(buckets)
                }
                1 -> {
                    val buckets = searchers.map { p -> async { runCatching { p.searchPlaylists(q, 12) }.getOrDefault(emptyList()) } }.awaitAll()
                    playlists = roundRobinMerge(buckets)
                }
                2 -> {
                    val buckets = searchers.map { p -> async { runCatching { p.searchAlbums(q, 12) }.getOrDefault(emptyList()) } }.awaitAll()
                    albums = roundRobinMerge(buckets)
                }
                else -> {
                    val buckets = searchers.map { p -> async { runCatching { p.searchArtists(q, 12) }.getOrDefault(emptyList()) } }.awaitAll()
                    artists = roundRobinMerge(buckets)
                }
            }
            searching = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvasBg)
            .statusBarsPadding()
    ) {
        Text(
            "聚合搜索",
            color = palette.textPrimary,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)
        )

        // 统一 42dp 全胶囊搜索栏 + 21dp 同圆角搜索按钮
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CodaSearchBar(
                text = keyword,
                placeholder = "搜索歌曲、歌手、专辑或歌单",
                barHeight = 42.dp,
                onTextChange = { keyword = it },
                onSubmit = { runSearch() },
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = { runSearch() },
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color.White),
                shape = RoundedCornerShape(21.dp),
                contentPadding = PaddingValues(horizontal = 18.dp),
                modifier = Modifier.height(42.dp)
            ) {
                Text(if (searching) "…" else "搜索", fontSize = 14.sp)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SEARCH_TABS.forEachIndexed { idx, label ->
                val selected = activeTab == idx
                Text(
                    label,
                    color = if (selected) palette.accent else palette.textSecondary,
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (selected) palette.accentSoft else Color.Transparent)
                        .clickable {
                            activeTab = idx
                            if (keyword.isNotBlank()) runSearch()
                        }
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }

        if (keyword.isBlank() && history.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 10.dp)
            ) {
                items(history) { h ->
                    Text(
                        h,
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.surfaceElevated)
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
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = (bottomInsetDp + 120).dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                when (activeTab) {
                    0 -> itemsIndexed(songs, key = { i, s -> "${s.stableKey}:$i" }) { idx, song ->
                        SongRowItem(
                            song = song,
                            liked = likedSongs.any { it.stableKey == song.stableKey },
                            onClick = { runtime.player.playQueue(songs, idx) },
                            onToggleLike = { runtime.toggleLike(song) },
                            onAddToPlaylist = { runtime.openPlaylistPicker(song) }
                        )
                    }
                    1 -> items(playlists, key = { "${it.provider}:${it.id}" }) { pl ->
                        SimpleEntityRow(pl.coverUrl, pl.title, "${pl.provider} · ${pl.trackCount ?: 0} 首", false) {
                            onOpenDetail(DetailRouteTarget.PlaylistTarget(pl))
                        }
                    }
                    2 -> items(albums, key = { "${it.provider}:${it.id}" }) { al ->
                        SimpleEntityRow(al.coverUrl, al.title, "${al.provider} · 专辑", false) {
                            onOpenDetail(DetailRouteTarget.AlbumTarget(al))
                        }
                    }
                    else -> items(artists, key = { "${it.provider}:${it.id}" }) { ar ->
                        SimpleEntityRow(ar.coverUrl, ar.name, "${ar.provider} · 歌手", true) {
                            onOpenDetail(DetailRouteTarget.ArtistTarget(ar))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SimpleEntityRow(
    coverUrl: String?,
    title: String,
    subtitle: String,
    circle: Boolean,
    onClick: () -> Unit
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
        AsyncImage(
            model = coverUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(46.dp)
                .clip(if (circle) CircleShape else RoundedCornerShape(10.dp))
                .background(palette.surfaceElevated)
        )
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = palette.textSecondary, fontSize = 11.sp)
        }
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
