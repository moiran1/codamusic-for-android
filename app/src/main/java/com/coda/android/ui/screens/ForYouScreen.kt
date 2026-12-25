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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.PlayArrow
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coda.android.AppRuntime
import com.coda.android.core.model.Song
import com.coda.android.ui.theme.LocalCodaPalette
import kotlinx.coroutines.launch

@Composable
fun ForYouScreen(
    runtime: AppRuntime,
    bottomInsetDp: Int,
    onGoSettings: () -> Unit
) {
    val palette = LocalCodaPalette.current
    val scope = rememberCoroutineScope()
    val pluginVersion by runtime.pluginManager.version.collectAsState()
    val likedSongs by runtime.likedSongs.collectAsState()
    val dislikedKeys by runtime.dislikedKeys.collectAsState()
    val history by runtime.playHistory.collectAsState()

    var recs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }

    fun refresh() {
        val searchers = runtime.pluginManager.getEnabledPlatforms().filter { it.canSearch() }
        if (searchers.isEmpty()) return
        loading = true
        scope.launch {
            val seeds = (likedSongs.map { it.artistText.substringBefore(" /") } +
                history.map { it.song.artistText.substringBefore(" /") })
                .filter { it.isNotBlank() }
                .distinct()
                .shuffled()
                .take(3)
                .ifEmpty { listOf("华语流行") }
            val merged = mutableListOf<Song>()
            val seen = mutableSetOf<String>()
            for (seed in seeds) {
                for (p in searchers.take(2)) {
                    val found = runCatching { p.searchSongs(seed, 10) }.getOrDefault(emptyList())
                    for (s in found) {
                        if (s.stableKey !in seen && s.stableKey !in dislikedKeys) {
                            seen.add(s.stableKey)
                            merged.add(s)
                        }
                    }
                }
            }
            recs = merged.shuffled().take(30)
            loading = false
        }
    }

    LaunchedEffect(pluginVersion) {
        if (recs.isEmpty()) refresh()
    }

    val visibleRecs = recs.filter { it.stableKey !in dislikedKeys }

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
            Column {
                Text("为你推荐", color = palette.textPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text("根据本地喜欢与常听记录生成", color = palette.textSecondary, fontSize = 12.sp)
            }
            Spacer(Modifier.weight(1f))
            Text(
                if (loading) "刷新中…" else "换一批",
                color = palette.accent,
                fontSize = 13.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.surfaceElevated)
                    .border(0.5.dp, palette.hairline, RoundedCornerShape(14.dp))
                    .clickable { refresh() }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }

        if (visibleRecs.isNotEmpty()) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { runtime.player.playQueue(visibleRecs, 0) },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color.White),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                    Text(" 播放全部 (${visibleRecs.size})", fontSize = 13.sp)
                }
            }
        }

        if (loading && visibleRecs.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = palette.accent)
            }
        } else if (visibleRecs.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("暂无推荐内容", color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    Text("导入支持搜索的插件后即可自动生成口味推荐", color = palette.textSecondary, fontSize = 12.sp)
                    Button(
                        onClick = onGoSettings,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color.White),
                        shape = RoundedCornerShape(18.dp)
                    ) { Text("管理插件") }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 8.dp, bottom = (bottomInsetDp + 120).dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(visibleRecs, key = { i, s -> "${s.stableKey}:$i" }) { idx, song ->
                    SongRowItem(
                        song = song,
                        liked = likedSongs.any { it.stableKey == song.stableKey },
                        onClick = { runtime.player.playQueue(visibleRecs, idx) },
                        onToggleLike = { runtime.toggleLike(song) },
                        onAddToPlaylist = { runtime.openPlaylistPicker(song) },
                        trailingExtra = {
                            Icon(
                                Icons.Rounded.Block,
                                contentDescription = "不感兴趣",
                                tint = palette.textMuted,
                                modifier = Modifier.size(30.dp).clickable { runtime.toggleDislike(song) }.padding(6.dp)
                            )
                        }
                    )
                }
            }
        }
    }
}
