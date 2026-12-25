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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.coda.android.AppRuntime
import com.coda.android.core.model.Artist
import com.coda.android.core.model.DetailRouteTarget
import com.coda.android.core.model.PlayMode
import com.coda.android.core.model.PlaybackStatus
import com.coda.android.core.player.LYRIC_CLOCK_TICK_MS
import com.coda.android.core.player.LYRIC_SCROLL_LEAD_MS
import com.coda.android.core.player.LyricClock
import com.coda.android.core.player.LyricClockAnchor
import com.coda.android.core.player.LyricParser
import com.coda.android.ui.components.CenteredModalContainer
import com.coda.android.ui.components.QueueModal
import com.coda.android.ui.components.VinylDiscView
import com.coda.android.ui.theme.LocalCodaPalette
import kotlinx.coroutines.delay

@Composable
fun NowPlayingSheet(
    runtime: AppRuntime,
    isWideScreen: Boolean,
    onOpenArtist: (DetailRouteTarget) -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalCodaPalette.current
    val ui by runtime.player.uiState.collectAsState()
    val progress by runtime.player.progressState.collectAsState()
    val vinylMode by runtime.vinylModeEnabled.collectAsState()
    val likedSongs by runtime.likedSongs.collectAsState()
    val song = ui.currentSong

    var showPortraitLyrics by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var showSourceSwitcher by remember { mutableStateOf(false) }
    var showTranslation by remember { mutableStateOf(true) }
    var isSeeking by remember { mutableStateOf(false) }
    var seekPreviewMs by remember { mutableFloatStateOf(0f) }

    // 33ms 轻量歌词插值时钟（缓冲期自动停外推，杜绝进度先多跑再跳回）
    var anchor by remember { mutableStateOf(LyricClockAnchor()) }
    var livePosMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(progress, ui.status, ui.isBuffering, ui.playbackSpeed) {
        anchor = LyricClock.reconcile(
            current = anchor,
            reportedPosMs = progress.positionMs,
            nowMs = progress.wallClockMs,
            playing = ui.status == PlaybackStatus.PLAYING,
            buffering = ui.isBuffering,
            playbackSpeed = ui.playbackSpeed,
            durationMs = progress.durationMs
        )
        livePosMs = LyricClock.computeInterpolatedPositionMs(anchor, System.currentTimeMillis())
    }

    LaunchedEffect(anchor.playing, anchor.buffering) {
        while (anchor.playing && !anchor.buffering) {
            livePosMs = LyricClock.computeInterpolatedPositionMs(anchor, System.currentTimeMillis())
            delay(LYRIC_CLOCK_TICK_MS)
        }
    }

    val activeLyricIdx = remember(ui.lyrics, livePosMs, ui.lyricOffsetMs) {
        LyricParser.findActiveLyricIndex(ui.lyrics, (livePosMs + ui.lyricOffsetMs + LYRIC_SCROLL_LEAD_MS).coerceAtLeast(0L))
    }

    BackHandler {
        when {
            showQueue -> showQueue = false
            showSourceSwitcher -> showSourceSwitcher = false
            else -> onClose()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF0B0B11))) {
        // 动态封面模糊流光背景
        if (!song?.coverUrl.isNullOrBlank()) {
            AsyncImage(
                model = song?.coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(72.dp),
                alpha = 0.45f
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color(0x880B0B12), Color(0xBB0B0B12), Color(0xEE09090E))))
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // 顶部栏
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(0x22FFFFFF))
                        .clickable { onClose() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.KeyboardArrowDown, "收起", tint = Color.White)
                }
                Spacer(Modifier.weight(1f))
                if (ui.activeSourceLabel.isNotBlank()) {
                    Text(
                        "⇄ ${ui.activeSourceLabel}",
                        color = Color(0xDDFFFFFF),
                        fontSize = 12.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0x22FFFFFF))
                            .clickable { showSourceSwitcher = true }
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
                Spacer(Modifier.weight(1f))
                if (!isWideScreen) {
                    Text(
                        if (showPortraitLyrics) "封面" else "歌词",
                        color = Color.White,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (showPortraitLyrics) palette.accent else Color(0x22FFFFFF))
                            .clickable { showPortraitLyrics = !showPortraitLyrics }
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                } else {
                    Box(modifier = Modifier.size(36.dp))
                }
            }

            if (isWideScreen) {
                // 宽屏双栏：左黑胶/封面，右逐字歌词
                Row(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 32.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(0.45f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        ArtworkBlock(song?.coverUrl, ui.status == PlaybackStatus.PLAYING, vinylMode, palette.accent, 250.dp)
                        Text(song?.title ?: "未在播放", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (song != null && song.artists.isNotEmpty()) "${song.artistText} ›" else "",
                            color = Color(0xFFC8C8D6),
                            fontSize = 14.sp,
                            modifier = Modifier.clickable(enabled = song != null && song.artists.isNotEmpty()) {
                                val first = song!!.artists.first()
                                onOpenArtist(DetailRouteTarget.ArtistTarget(Artist(first.id ?: "", song.provider, first.name, coverUrl = first.coverUrl)))
                            }
                        )
                    }
                    LyricPanel(
                        ui = ui,
                        activeIndex = activeLyricIdx,
                        wideMode = true,
                        showTranslation = showTranslation,
                        onToggleTranslation = { showTranslation = !showTranslation },
                        onOffsetDelta = { runtime.player.adjustLyricOffset(it) },
                        onSeekLine = { runtime.player.seekTo(it) },
                        onTapBlank = {},
                        modifier = Modifier.weight(0.55f).fillMaxHeight()
                    )
                }
            } else {
                // 竖屏：点击封面/胶片切换歌词页，点击歌词空白区返回封面/胶片
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (!showPortraitLyrics) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                            modifier = Modifier.padding(horizontal = 24.dp)
                        ) {
                            Box(modifier = Modifier.clickable { showPortraitLyrics = true }) {
                                ArtworkBlock(song?.coverUrl, ui.status == PlaybackStatus.PLAYING, vinylMode, palette.accent, 268.dp)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(song?.title ?: "未在播放", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    if (song != null && song.artists.isNotEmpty()) "${song.artistText} ›" else "轻触封面查看歌词",
                                    color = Color(0xFFC8C8D6),
                                    fontSize = 14.sp,
                                    modifier = Modifier.clickable(enabled = song != null && song.artists.isNotEmpty()) {
                                        val first = song!!.artists.first()
                                        onOpenArtist(DetailRouteTarget.ArtistTarget(Artist(first.id ?: "", song.provider, first.name, coverUrl = first.coverUrl)))
                                    }
                                )
                            }
                        }
                    } else {
                        LyricPanel(
                            ui = ui,
                            activeIndex = activeLyricIdx,
                            wideMode = false,
                            showTranslation = showTranslation,
                            onToggleTranslation = { showTranslation = !showTranslation },
                            onOffsetDelta = { runtime.player.adjustLyricOffset(it) },
                            onSeekLine = { runtime.player.seekTo(it) },
                            onTapBlank = { showPortraitLyrics = false },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }

            if (ui.errorMessage.isNotBlank()) {
                Text(
                    ui.errorMessage,
                    color = Color(0xFFFFB4AB),
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)
                )
            }

            // 进度条（拖动期间本地预览，松手提交 seek，绝不并发打爆播放器）
            val dur = progress.durationMs.coerceAtLeast(1L).toFloat()
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp)) {
                Slider(
                    value = (if (isSeeking) seekPreviewMs else livePosMs.toFloat()).coerceIn(0f, dur),
                    valueRange = 0f..dur,
                    onValueChange = {
                        isSeeking = true
                        seekPreviewMs = it
                    },
                    onValueChangeFinished = {
                        isSeeking = false
                        runtime.player.seekTo(seekPreviewMs.toLong())
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = palette.accent,
                        inactiveTrackColor = Color(0x38FFFFFF)
                    )
                )
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(formatMs(if (isSeeking) seekPreviewMs.toLong() else livePosMs), color = Color(0xFFB8B8C8), fontSize = 11.sp)
                    Spacer(Modifier.weight(1f))
                    Text(formatMs(progress.durationMs), color = Color(0xFFB8B8C8), fontSize = 11.sp)
                }
            }

            // 底部控制舱
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                Icon(
                    imageVector = when (ui.playMode) {
                        PlayMode.SEQUENTIAL -> Icons.Rounded.Repeat
                        PlayMode.SHUFFLE -> Icons.Rounded.Shuffle
                        PlayMode.SINGLE -> Icons.Rounded.RepeatOne
                    },
                    contentDescription = ui.playMode.label,
                    tint = Color(0xDDFFFFFF),
                    modifier = Modifier.size(28.dp).clickable { runtime.player.cyclePlayMode() }.padding(2.dp)
                )
                Icon(Icons.Rounded.SkipPrevious, "上一首", tint = Color.White, modifier = Modifier.size(36.dp).clickable { runtime.player.previous() })
                Box(
                    modifier = Modifier
                        .size(62.dp)
                        .clip(CircleShape)
                        .background(palette.accent)
                        .clickable { runtime.player.togglePlayPause() },
                    contentAlignment = Alignment.Center
                ) {
                    if (ui.status == PlaybackStatus.LOADING) {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp, modifier = Modifier.size(26.dp))
                    } else {
                        Icon(
                            if (ui.status == PlaybackStatus.PLAYING) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            null,
                            tint = Color.White,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }
                Icon(Icons.Rounded.SkipNext, "下一首", tint = Color.White, modifier = Modifier.size(36.dp).clickable { runtime.player.next() })
                Icon(Icons.Rounded.QueueMusic, "队列", tint = Color(0xDDFFFFFF), modifier = Modifier.size(28.dp).clickable { showQueue = true }.padding(2.dp))
            }

            if (song != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val liked = likedSongs.any { it.stableKey == song.stableKey }
                    Icon(
                        if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        "喜欢",
                        tint = if (liked) palette.accent else Color(0xCCFFFFFF),
                        modifier = Modifier.size(26.dp).clickable { runtime.toggleLike(song) }.padding(2.dp)
                    )
                    Icon(Icons.Rounded.Block, "不感兴趣", tint = Color(0xCCFFFFFF), modifier = Modifier.size(26.dp).clickable { runtime.toggleDislike(song) }.padding(2.dp))
                    Icon(Icons.Rounded.Add, "加歌单", tint = Color(0xCCFFFFFF), modifier = Modifier.size(26.dp).clickable { runtime.openPlaylistPicker(song) }.padding(2.dp))
                    Icon(Icons.Rounded.SwapHoriz, "换源", tint = Color(0xCCFFFFFF), modifier = Modifier.size(26.dp).clickable { showSourceSwitcher = true }.padding(2.dp))
                }
            }
        }

        if (showQueue) {
            QueueModal(
                queue = ui.queue,
                currentIndex = ui.currentIndex,
                onPlayAt = {
                    runtime.player.playAt(it)
                    showQueue = false
                },
                onRemoveAt = { runtime.player.removeFromQueue(it) },
                onDismiss = { showQueue = false }
            )
        }

        if (showSourceSwitcher && song != null) {
            val platforms = runtime.pluginManager.getEnabledPlatforms()
            val lxList = runtime.pluginManager.getLxRuntimes()
            CenteredModalContainer(title = "切换播放音源", onDismiss = { showSourceSwitcher = false }) {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(platforms) { _, p ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.surfaceElevated)
                                .clickable {
                                    runtime.player.switchToSource(p.sourceId)
                                    showSourceSwitcher = false
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            Text("${p.displayName}（官方/插件）", color = palette.textPrimary, fontSize = 14.sp)
                        }
                    }
                    itemsIndexed(lxList) { _, lx ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.surfaceElevated)
                                .clickable {
                                    runtime.player.switchToSource("lx:${lx.id}")
                                    showSourceSwitcher = false
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            Text("LX：${lx.metadata.name.ifBlank { lx.id }}", color = palette.textPrimary, fontSize = 14.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtworkBlock(coverUrl: String?, isPlaying: Boolean, vinylMode: Boolean, accent: Color, size: androidx.compose.ui.unit.Dp) {
    if (vinylMode) {
        VinylDiscView(coverUrl = coverUrl, isPlaying = isPlaying, discSize = size, accentColor = accent)
    } else if (!coverUrl.isNullOrBlank()) {
        AsyncImage(
            model = coverUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(RoundedCornerShape(22.dp)).border(1.dp, Color(0x28FFFFFF), RoundedCornerShape(22.dp))
        )
    } else {
        Box(
            modifier = Modifier.size(size).clip(RoundedCornerShape(22.dp)).background(Color(0xFF1F1F2C)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.MusicNote, null, tint = Color(0x88FFFFFF), modifier = Modifier.size(64.dp))
        }
    }
}

@Composable
private fun LyricPanel(
    ui: com.coda.android.core.player.PlayerUiState,
    activeIndex: Int,
    wideMode: Boolean,
    showTranslation: Boolean,
    onToggleTranslation: () -> Unit,
    onOffsetDelta: (Long) -> Unit,
    onSeekLine: (Long) -> Unit,
    onTapBlank: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalCodaPalette.current
    val listState = rememberLazyListState()

    LaunchedEffect(activeIndex) {
        if (activeIndex >= 0 && activeIndex < ui.lyrics.size) {
            listState.animateScrollToItem((activeIndex - 2).coerceAtLeast(0))
        }
    }

    Box(modifier = modifier.clickable { onTapBlank() }) {
        if (ui.lyrics.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("暂无同步歌词（轻触空白返回）", color = Color(0x99FFFFFF), fontSize = 15.sp)
            }
        } else {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(vertical = 120.dp, horizontal = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(ui.lyrics) { idx, line ->
                    val active = idx == activeIndex
                    Column(
                        modifier = Modifier.fillMaxWidth().clickable { onSeekLine(line.startMs) },
                        horizontalAlignment = if (wideMode) Alignment.Start else Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = line.text,
                            color = if (active) Color.White else Color(0x66FFFFFF),
                            fontSize = if (active) 24.sp else 18.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            textAlign = if (wideMode) TextAlign.Start else TextAlign.Center
                        )
                        if (showTranslation && !line.translation.isNullOrBlank()) {
                            Text(
                                text = line.translation,
                                color = if (active) Color(0xCCFFFFFF) else Color(0x44FFFFFF),
                                fontSize = if (active) 14.sp else 12.sp,
                                textAlign = if (wideMode) TextAlign.Start else TextAlign.Center,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0x33000000))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("-0.1s", color = Color.White, fontSize = 11.sp, modifier = Modifier.clickable { onOffsetDelta(-100L) })
                Text("${String.format("%.1f", ui.lyricOffsetMs / 1000f)}s", color = Color(0xCCFFFFFF), fontSize = 11.sp)
                Text("+0.1s", color = Color.White, fontSize = 11.sp, modifier = Modifier.clickable { onOffsetDelta(100L) })
                Text(
                    "译",
                    color = if (showTranslation) palette.accent else Color(0x88FFFFFF),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { onToggleTranslation() }
                )
            }
        }
    }
}

private fun formatMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val m = totalSec / 60L
    val s = totalSec % 60L
    return String.format("%02d:%02d", m, s)
}
