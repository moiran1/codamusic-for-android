package com.coda.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coda.android.AppRuntime
import com.coda.android.core.model.DetailRouteTarget
import com.coda.android.core.model.Playlist
import com.coda.android.ui.components.CenteredModalContainer
import com.coda.android.ui.components.CodaSearchBar
import com.coda.android.ui.theme.LocalCodaPalette

@Composable
fun LibraryScreen(
    runtime: AppRuntime,
    bottomInsetDp: Int,
    onSubPageChange: (Boolean) -> Unit,
    onOpenDetail: (DetailRouteTarget) -> Unit,
    onOpenStats: () -> Unit
) {
    val palette = LocalCodaPalette.current
    val likedSongs by runtime.likedSongs.collectAsState()
    val localPlaylists by runtime.localPlaylists.collectAsState()
    val history by runtime.playHistory.collectAsState()
    val stats by runtime.playStats.collectAsState()
    val animEnabled by runtime.transitionAnimEnabled.collectAsState()

    var activeSection by remember { mutableStateOf("none") }
    var filterText by remember { mutableStateOf("") }
    var showCreateDialog by remember { mutableStateOf(false) }
    var newPlName by remember { mutableStateOf("") }

    fun setSection(sec: String) {
        activeSection = sec
        filterText = ""
        onSubPageChange(sec != "none")
    }

    BackHandler(enabled = showCreateDialog || activeSection != "none") {
        if (showCreateDialog) showCreateDialog = false
        else setSection("none")
    }

    Box(modifier = Modifier.fillMaxSize().background(palette.canvasBg)) {
        // 底层：音乐库主页常驻（保留滚动位置）
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("音乐库", color = palette.textPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text(
                    "+ 新建歌单",
                    color = palette.accent,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.surfaceElevated)
                        .clickable {
                            newPlName = ""
                            showCreateDialog = true
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 4.dp).let {
                    PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = (bottomInsetDp + 120).dp)
                },
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        ShortcutTile("最近播放", "${history.size} 首", Modifier.weight(1f)) { setSection("history") }
                        ShortcutTile("边播缓存", "${runtime.cacheManager.getCacheBytes() / (1024 * 1024)} MB", Modifier.weight(1f)) { setSection("cache") }
                        ShortcutTile("听歌统计", "${stats.sumOf { it.playCount }} 次", Modifier.weight(1f)) { onOpenStats() }
                    }
                }
                item {
                    // 我喜欢的音乐（本地）
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(palette.surfaceBg)
                            .border(0.5.dp, palette.hairline, RoundedCornerShape(16.dp))
                            .clickable {
                                onOpenDetail(
                                    DetailRouteTarget.LikedTarget(
                                        provider = "local",
                                        title = "我喜欢的音乐（本地）",
                                        subtitle = "跨平台本地收藏，无需登录",
                                        coverUrl = likedSongs.firstOrNull()?.coverUrl,
                                        presetSongs = likedSongs
                                    )
                                )
                            }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.size(50.dp).clip(RoundedCornerShape(12.dp)).background(palette.accent),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Favorite, null, tint = Color.White, modifier = Modifier.size(24.dp))
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("我喜欢的音乐（本地）", color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text("${likedSongs.size} 首曲目 · 点击查看列表", color = palette.textSecondary, fontSize = 12.sp)
                        }
                        Icon(
                            Icons.Rounded.PlayArrow,
                            null,
                            tint = palette.textPrimary,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(17.dp))
                                .background(palette.surfaceElevated)
                                .clickable {
                                    if (likedSongs.isNotEmpty()) runtime.player.playQueue(likedSongs, 0)
                                }
                                .padding(6.dp)
                        )
                    }
                }
                item {
                    Text("本地歌单 (${localPlaylists.size})", color = palette.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
                if (localPlaylists.isEmpty()) {
                    item {
                        Text("暂无本地歌单，点击右上角「+ 新建歌单」创建", color = palette.textSecondary, fontSize = 13.sp)
                    }
                } else {
                    items(localPlaylists, key = { it.id }) { pl ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.surfaceBg)
                                .clickable {
                                    onOpenDetail(
                                        DetailRouteTarget.PlaylistTarget(
                                            Playlist(
                                                id = pl.id,
                                                provider = "local",
                                                title = pl.title,
                                                description = pl.description,
                                                coverUrl = pl.songs.firstOrNull()?.coverUrl,
                                                trackCount = pl.songs.size,
                                                creatorName = "本地歌单",
                                                isOwned = true
                                            )
                                        )
                                    )
                                }
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(pl.title, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                Text("${pl.songs.size} 首 · 本地歌单", color = palette.textSecondary, fontSize = 12.sp)
                            }
                            Text(
                                "删除",
                                color = palette.danger,
                                fontSize = 12.sp,
                                modifier = Modifier.clickable { runtime.deleteLocalPlaylist(pl.id) }.padding(6.dp)
                            )
                        }
                    }
                }
            }
        }

        // 上层：100% 不透明二级子页叠层（工具栏与统一搜索框固定顶部，绝不飘到中间）
        AnimatedVisibility(
            visible = activeSection != "none",
            enter = if (animEnabled) slideInHorizontally(tween(220)) { it } else slideInHorizontally(tween(0)) { 0 },
            exit = if (animEnabled) slideOutHorizontally(tween(200)) { it } else slideOutHorizontally(tween(0)) { 0 }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.canvasBg)
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.clickable { setSection("none") }.padding(end = 8.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, null, tint = palette.accent)
                        Text("音乐库", color = palette.accent, fontSize = 15.sp)
                    }
                    Text(
                        when (activeSection) {
                            "history" -> "最近播放 (${history.size})"
                            else -> "边播缓存"
                        },
                        color = palette.textPrimary,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    if (activeSection == "history" && history.isNotEmpty()) {
                        Text(
                            "清空",
                            color = palette.danger,
                            fontSize = 12.sp,
                            modifier = Modifier.clickable { runtime.clearHistory() }.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                if (activeSection == "history") {
                    val filtered = remember(history, filterText) {
                        val q = filterText.trim().lowercase()
                        if (q.isEmpty()) history
                        else history.filter {
                            it.song.title.lowercase().contains(q) || it.song.artistText.lowercase().contains(q)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (filtered.isNotEmpty()) {
                            Button(
                                onClick = { runtime.player.playQueue(filtered.map { it.song }, 0) },
                                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color.White),
                                shape = RoundedCornerShape(17.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp),
                                modifier = Modifier.height(34.dp)
                            ) { Text("播放全部", fontSize = 12.sp) }
                        }
                        CodaSearchBar(
                            text = filterText,
                            placeholder = "筛选歌曲 / 歌手",
                            barHeight = 34.dp,
                            onTextChange = { filterText = it },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 8.dp, bottom = (bottomInsetDp + 120).dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        itemsIndexed(filtered, key = { i, h -> "${h.song.stableKey}:$i" }) { idx, entry ->
                            SongRowItem(
                                song = entry.song,
                                liked = likedSongs.any { it.stableKey == entry.song.stableKey },
                                onClick = { runtime.player.playQueue(filtered.map { it.song }, idx) },
                                onToggleLike = { runtime.toggleLike(entry.song) },
                                onAddToPlaylist = { runtime.openPlaylistPicker(entry.song) }
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            "Media3 真·边播边缓已开启：同一条网络流边播边落盘，不消耗双倍流量，拖动进度秒开。",
                            color = palette.textSecondary,
                            fontSize = 13.sp,
                            lineHeight = 20.sp
                        )
                        Text(
                            "当前缓存占用：${runtime.cacheManager.getCacheBytes() / (1024 * 1024)} MB / 上限 ${runtime.cacheManager.getMaxLimitMb()} MB",
                            color = palette.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Button(
                            onClick = {
                                runtime.cacheManager.clearAll()
                                runtime.showToast("已清理播放缓存")
                                setSection("none")
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated, contentColor = palette.textPrimary),
                            shape = RoundedCornerShape(16.dp)
                        ) { Text("清理全部播放缓存") }
                    }
                }
            }
        }

        if (showCreateDialog) {
            CenteredModalContainer(title = "新建本地歌单", onDismiss = { showCreateDialog = false }) {
                OutlinedTextField(
                    value = newPlName,
                    onValueChange = { newPlName = it },
                    placeholder = { Text("输入歌单名称", color = palette.textMuted) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary,
                        focusedBorderColor = palette.accent,
                        unfocusedBorderColor = palette.hairlineStrong
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        if (newPlName.isNotBlank()) {
                            runtime.createLocalPlaylist(newPlName)
                            showCreateDialog = false
                            runtime.showToast("已创建本地歌单")
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color.White),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("创建") }
            }
        }
    }
}

@Composable
private fun ShortcutTile(title: String, subtitle: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val palette = LocalCodaPalette.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(palette.surfaceBg)
            .border(0.5.dp, palette.hairline, RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(12.dp)
    ) {
        Text(title, color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(3.dp))
        Text(subtitle, color = palette.textSecondary, fontSize = 11.sp)
    }
}
