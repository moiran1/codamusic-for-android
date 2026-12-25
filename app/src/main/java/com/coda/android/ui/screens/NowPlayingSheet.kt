package com.coda.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material.icons.rounded.Album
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
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coda.android.AppRuntime
import com.coda.android.core.model.Artist
import com.coda.android.core.model.AudioQuality
import com.coda.android.core.model.DetailRouteTarget
import com.coda.android.core.model.PlayMode
import com.coda.android.core.model.PlaybackStatus
import com.coda.android.core.player.LYRIC_CLOCK_TICK_MS
import com.coda.android.core.player.LYRIC_SCROLL_LEAD_MS
import com.coda.android.core.player.LyricClock
import com.coda.android.core.player.LyricClockAnchor
import com.coda.android.core.player.LyricParser
import com.coda.android.ui.components.AudioWaveformVisualizer
import com.coda.android.ui.components.CenteredModalContainer
import com.coda.android.ui.components.CodaAsyncCover
import com.coda.android.ui.components.CodaProgressSlider
import com.coda.android.ui.components.FluidAmbientBackground
import com.coda.android.ui.components.QueueModal
import com.coda.android.ui.components.VinylDiscView
import com.coda.android.ui.components.platformDisplayLabel
import com.coda.android.ui.theme.LocalCodaPalette
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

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
    var showQualityDialog by remember { mutableStateOf(false) }
    var showTranslation by remember { mutableStateOf(true) }
    var showRomanization by remember { mutableStateOf(false) }
    var isSeeking by remember { mutableStateOf(false) }
    var seekPreviewMs by remember { mutableFloatStateOf(0f) }

    // 顶部下拉跟手收起
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val animatedOffsetY by animateFloatAsState(
        targetValue = dragOffsetY,
        animationSpec = spring(stiffness = 420f, dampingRatio = 0.85f),
        label = "sheetDrag"
    )

    // 33ms 轻量歌词插值时钟（缓冲期自动停外推）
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
            showQualityDialog -> showQualityDialog = false
            else -> onClose()
        }
    }

    val isPlaying = ui.status == PlaybackStatus.PLAYING
    val liked = song != null && likedSongs.any { it.stableKey == song.stableKey }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .offset { IntOffset(0, animatedOffsetY.roundToInt().coerceAtLeast(0)) }
            .background(Color(0xFF09090E))
    ) {
        // 全版本 Android / 卓易通 100% 兼容动态封面流光背景
        FluidAmbientBackground(
            coverUrl = song?.coverUrl,
            accent = palette.accent,
            animate = isPlaying
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // 顶部栏（支持下拉手势收起）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (dragOffsetY > 140f) onClose()
                                dragOffsetY = 0f
                            },
                            onDragCancel = { dragOffsetY = 0f },
                            onVerticalDrag = { _, dragAmount ->
                                dragOffsetY = (dragOffsetY + dragAmount).coerceAtLeast(0f)
                            }
                        )
                    }
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(0x24FFFFFF))
                        .border(0.6.dp, Color(0x30FFFFFF), CircleShape)
                        .clickable { onClose() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.KeyboardArrowDown, "收起", tint = Color.White, modifier = Modifier.size(22.dp))
                }

                Spacer(Modifier.weight(1f))

                if (ui.activeSourceLabel.isNotBlank() || (song != null && song.provider.isNotBlank())) {
                    val label = ui.activeSourceLabel.ifBlank { platformDisplayLabel(song?.provider ?: "") }
                    Text(
                        text = "⇄ $label",
                        color = Color(0xEEFFFFFF),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0x22FFFFFF))
                            .border(0.6.dp, Color(0x2EFFFFFF), RoundedCornerShape(16.dp))
                            .clickable { if (song != null) showSourceSwitcher = true }
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }

                Spacer(Modifier.weight(1f))

                if (isWideScreen) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color(0x22FFFFFF))
                            .border(0.6.dp, Color(0x2EFFFFFF), RoundedCornerShape(18.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("队列", color = Color(0xEEFFFFFF), fontSize = 12.sp, modifier = Modifier.clickable { showQueue = true })
                        Text(
                            if (vinylMode) "黑胶" else "封面",
                            color = palette.accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { runtime.setVinylModeEnabled(!vinylMode) }
                        )
                        Text("音质", color = Color(0xEEFFFFFF), fontSize = 12.sp, modifier = Modifier.clickable { showQualityDialog = true })
                    }
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (showPortraitLyrics) "封面" else "歌词",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (showPortraitLyrics) palette.accent else Color(0x24FFFFFF))
                                .border(0.6.dp, Color(0x2EFFFFFF), RoundedCornerShape(16.dp))
                                .clickable { showPortraitLyrics = !showPortraitLyrics }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color(0x24FFFFFF))
                                .border(0.6.dp, Color(0x2EFFFFFF), CircleShape)
                                .clickable { runtime.setVinylModeEnabled(!vinylMode) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Album, "切换黑胶", tint = if (vinylMode) palette.accent else Color.White, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            if (isWideScreen) {
                // 宽屏双栏：左 44% 黑胶+标题+歌手+频谱，右 56% 逐字歌词
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 36.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(0.44f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        ArtworkBlock(
                            coverUrl = song?.coverUrl,
                            isPlaying = isPlaying,
                            vinylMode = vinylMode,
                            accent = palette.accent,
                            size = 248.dp
                        )
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 12.dp)
                        ) {
                            Text(
                                text = song?.title ?: "未在播放",
                                color = Color.White,
                                fontSize = 23.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = if (song != null && song.artists.isNotEmpty()) "${song.artistText} ›" else "",
                                color = Color(0xCCFFFFFF),
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.clickable(enabled = song != null && song.artists.isNotEmpty()) {
                                    val first = song!!.artists.first()
                                    onOpenArtist(
                                        DetailRouteTarget.ArtistTarget(
                                            Artist(first.id ?: "", song.provider, first.name, coverUrl = first.coverUrl)
                                        )
                                    )
                                }
                            )
                        }
                        AudioWaveformVisualizer(
                            isPlaying = isPlaying,
                            accentColor = palette.accent,
                            modifier = Modifier.width(156.dp),
                            barCount = 24
                        )
                    }

                    LyricPanel(
                        ui = ui,
                        livePosMs = livePosMs + ui.lyricOffsetMs,
                        activeIndex = activeLyricIdx,
                        wideMode = true,
                        showTranslation = showTranslation,
                        showRomanization = showRomanization,
                        onToggleTranslation = { showTranslation = !showTranslation },
                        onToggleRomanization = { showRomanization = !showRomanization },
                        onOffsetDelta = { runtime.player.adjustLyricOffset(it) },
                        onSeekLine = { runtime.player.seekTo(it) },
                        onTapBlank = {},
                        modifier = Modifier.weight(0.56f).fillMaxHeight()
                    )
                }
            } else {
                // 竖屏：点击封面/胶片切换歌词页，点击歌词空白区返回封面/胶片
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (!showPortraitLyrics) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            modifier = Modifier.padding(horizontal = 24.dp)
                        ) {
                            Box(modifier = Modifier.clickable { showPortraitLyrics = true }) {
                                ArtworkBlock(
                                    coverUrl = song?.coverUrl,
                                    isPlaying = isPlaying,
                                    vinylMode = vinylMode,
                                    accent = palette.accent,
                                    size = 264.dp
                                )
                            }
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = song?.title ?: "未在播放",
                                    color = Color.White,
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (song != null && song.artists.isNotEmpty()) "${song.artistText} ›" else "轻触封面查看歌词",
                                    color = Color(0xCCFFFFFF),
                                    fontSize = 14.sp,
                                    modifier = Modifier.clickable(enabled = song != null && song.artists.isNotEmpty()) {
                                        val first = song!!.artists.first()
                                        onOpenArtist(
                                            DetailRouteTarget.ArtistTarget(
                                                Artist(first.id ?: "", song.provider, first.name, coverUrl = first.coverUrl)
                                            )
                                        )
                                    }
                                )
                            }
                            AudioWaveformVisualizer(
                                isPlaying = isPlaying,
                                accentColor = palette.accent,
                                modifier = Modifier.width(148.dp),
                                barCount = 22
                            )
                        }
                    } else {
                        LyricPanel(
                            ui = ui,
                            livePosMs = livePosMs + ui.lyricOffsetMs,
                            activeIndex = activeLyricIdx,
                            wideMode = false,
                            showTranslation = showTranslation,
                            showRomanization = showRomanization,
                            onToggleTranslation = { showTranslation = !showTranslation },
                            onToggleRomanization = { showRomanization = !showRomanization },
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

            // 进度条 + 底控舱
            val dur = progress.durationMs.coerceAtLeast(1L).toFloat()
            val sliderVal = (if (isSeeking) seekPreviewMs else livePosMs.toFloat()).coerceIn(0f, dur)

            if (isWideScreen) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0x22000000))
                        .padding(horizontal = 28.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(formatMs(sliderVal.toLong()), color = Color(0xB8FFFFFF), fontSize = 11.sp, modifier = Modifier.width(40.dp))
                        CodaProgressSlider(
                            value = sliderVal,
                            valueRange = 0f..dur,
                            accentColor = palette.accent,
                            onValueChange = {
                                isSeeking = true
                                seekPreviewMs = it
                            },
                            onValueChangeFinished = {
                                isSeeking = false
                                runtime.player.seekTo(seekPreviewMs.toLong())
                            },
                            modifier = Modifier.weight(1f)
                        )
                        Text(formatMs(progress.durationMs), color = Color(0xB8FFFFFF), fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.width(40.dp))
                    }

                    // 三段黄金对称底控舱（对齐鸿蒙 v0.8.4）
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GlassCircleBtn(
                                icon = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                tint = if (liked) palette.accent else Color(0xE0FFFFFF),
                                onClick = { if (song != null) runtime.toggleLike(song) }
                            )
                            GlassCircleBtn(
                                icon = Icons.Rounded.Block,
                                tint = Color(0xCCFFFFFF),
                                onClick = { if (song != null) runtime.toggleDislike(song) }
                            )
                            GlassCircleBtn(
                                icon = Icons.Rounded.Add,
                                tint = Color(0xE0FFFFFF),
                                onClick = { if (song != null) runtime.openPlaylistPicker(song) }
                            )
                            GlassPillBtn(Icons.Rounded.Tune, ui.desiredQuality.label) { showQualityDialog = true }
                            GlassPillBtn(Icons.Rounded.SwapHoriz, "换源") { if (song != null) showSourceSwitcher = true }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = playModeIcon(ui.playMode),
                                contentDescription = ui.playMode.label,
                                tint = if (ui.playMode == PlayMode.SEQUENTIAL) Color(0xCCFFFFFF) else palette.accent,
                                modifier = Modifier.size(28.dp).clip(CircleShape).clickable { runtime.player.cyclePlayMode() }.padding(3.dp)
                            )
                            Icon(
                                Icons.Rounded.SkipPrevious,
                                "上一首",
                                tint = Color.White,
                                modifier = Modifier.size(34.dp).clip(CircleShape).clickable { runtime.player.previous() }
                            )
                            // 鸿蒙标志性纯白高质感播放圆钮
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .shadow(18.dp, CircleShape, ambientColor = Color.Black, spotColor = Color.Black)
                                    .clip(CircleShape)
                                    .background(Color(0xFFF5F5F7))
                                    .clickable { runtime.player.togglePlayPause() },
                                contentAlignment = Alignment.Center
                            ) {
                                if (ui.status == PlaybackStatus.LOADING) {
                                    CircularProgressIndicator(color = Color(0xFF14141A), strokeWidth = 2.5.dp, modifier = Modifier.size(24.dp))
                                } else {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        tint = Color(0xFF111116),
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }
                            Icon(
                                Icons.Rounded.SkipNext,
                                "下一首",
                                tint = Color.White,
                                modifier = Modifier.size(34.dp).clip(CircleShape).clickable { runtime.player.next() }
                            )
                            Icon(
                                Icons.Rounded.QueueMusic,
                                "队列",
                                tint = Color(0xCCFFFFFF),
                                modifier = Modifier.size(28.dp).clip(CircleShape).clickable { showQueue = true }.padding(3.dp)
                            )
                        }

                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GlassPillBtn(
                                icon = null,
                                text = if (showTranslation) "译文 开" else "译文 关",
                                active = showTranslation,
                                onClick = { showTranslation = !showTranslation }
                            )
                            Spacer(Modifier.width(8.dp))
                            GlassPillBtn(
                                icon = Icons.Rounded.QueueMusic,
                                text = "队列 ${ui.queue.size}",
                                onClick = { showQueue = true }
                            )
                        }
                    }
                }
            } else {
                // 竖屏紧凑优雅底控区
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp)) {
                    CodaProgressSlider(
                        value = sliderVal,
                        valueRange = 0f..dur,
                        accentColor = palette.accent,
                        onValueChange = {
                            isSeeking = true
                            seekPreviewMs = it
                        },
                        onValueChangeFinished = {
                            isSeeking = false
                            runtime.player.seekTo(seekPreviewMs.toLong())
                        }
                    )
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                        Text(formatMs(sliderVal.toLong()), color = Color(0xB8FFFFFF), fontSize = 11.sp)
                        Spacer(Modifier.weight(1f))
                        Text(formatMs(progress.durationMs), color = Color(0xB8FFFFFF), fontSize = 11.sp)
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        Icon(
                            imageVector = playModeIcon(ui.playMode),
                            contentDescription = ui.playMode.label,
                            tint = if (ui.playMode == PlayMode.SEQUENTIAL) Color(0xCCFFFFFF) else palette.accent,
                            modifier = Modifier.size(30.dp).clip(CircleShape).clickable { runtime.player.cyclePlayMode() }.padding(3.dp)
                        )
                        Icon(
                            Icons.Rounded.SkipPrevious,
                            "上一首",
                            tint = Color.White,
                            modifier = Modifier.size(38.dp).clip(CircleShape).clickable { runtime.player.previous() }
                        )
                        Box(
                            modifier = Modifier
                                .size(66.dp)
                                .shadow(20.dp, CircleShape, ambientColor = Color.Black, spotColor = Color.Black)
                                .clip(CircleShape)
                                .background(Color(0xFFF5F5F7))
                                .clickable { runtime.player.togglePlayPause() },
                            contentAlignment = Alignment.Center
                        ) {
                            if (ui.status == PlaybackStatus.LOADING) {
                                CircularProgressIndicator(color = Color(0xFF14141A), strokeWidth = 2.6.dp, modifier = Modifier.size(26.dp))
                            } else {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = Color(0xFF111116),
                                    modifier = Modifier.size(36.dp)
                                )
                            }
                        }
                        Icon(
                            Icons.Rounded.SkipNext,
                            "下一首",
                            tint = Color.White,
                            modifier = Modifier.size(38.dp).clip(CircleShape).clickable { runtime.player.next() }
                        )
                        Icon(
                            Icons.Rounded.QueueMusic,
                            "队列",
                            tint = Color(0xDDFFFFFF),
                            modifier = Modifier.size(30.dp).clip(CircleShape).clickable { showQueue = true }.padding(3.dp)
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GlassCircleBtn(
                            icon = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            tint = if (liked) palette.accent else Color(0xE0FFFFFF),
                            onClick = { if (song != null) runtime.toggleLike(song) }
                        )
                        GlassCircleBtn(
                            icon = Icons.Rounded.Block,
                            tint = Color(0xCCFFFFFF),
                            onClick = { if (song != null) runtime.toggleDislike(song) }
                        )
                        GlassCircleBtn(
                            icon = Icons.Rounded.Add,
                            tint = Color(0xE0FFFFFF),
                            onClick = { if (song != null) runtime.openPlaylistPicker(song) }
                        )
                        GlassPillBtn(Icons.Rounded.Tune, ui.desiredQuality.label.substringBefore(" ")) { showQualityDialog = true }
                        GlassCircleBtn(
                            icon = Icons.Rounded.SwapHoriz,
                            tint = Color(0xE0FFFFFF),
                            onClick = { if (song != null) showSourceSwitcher = true }
                        )
                    }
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

        if (showQualityDialog) {
            CenteredModalContainer(title = "选择播放音质", onDismiss = { showQualityDialog = false }) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AudioQuality.entries.forEach { q ->
                        val active = ui.desiredQuality == q
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (active) palette.accentSoft else palette.surfaceElevated)
                                .border(0.8.dp, if (active) palette.accentBorder else palette.hairline, RoundedCornerShape(12.dp))
                                .clickable {
                                    runtime.setDesiredQuality(q)
                                    showQualityDialog = false
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(q.label, color = if (active) palette.accent else palette.textPrimary, fontSize = 14.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                            Spacer(Modifier.weight(1f))
                            if (active) Text("当前", color = palette.accent, fontSize = 12.sp)
                        }
                    }
                }
            }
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
                                .border(0.5.dp, palette.hairline, RoundedCornerShape(12.dp))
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
                                .border(0.5.dp, palette.hairline, RoundedCornerShape(12.dp))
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

private fun playModeIcon(mode: PlayMode) = when (mode) {
    PlayMode.SEQUENTIAL -> Icons.Rounded.Repeat
    PlayMode.SHUFFLE -> Icons.Rounded.Shuffle
    PlayMode.SINGLE -> Icons.Rounded.RepeatOne
}

@Composable
private fun GlassCircleBtn(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(Color(0x1EFFFFFF))
            .border(0.6.dp, Color(0x2AFFFFFF), CircleShape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun GlassPillBtn(
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    text: String,
    active: Boolean = false,
    onClick: () -> Unit
) {
    val palette = LocalCodaPalette.current
    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(if (active) palette.accentSoft else Color(0x1EFFFFFF))
            .border(0.6.dp, if (active) palette.accentBorder else Color(0x2AFFFFFF), RoundedCornerShape(17.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (icon != null) Icon(icon, null, tint = if (active) palette.accent else Color(0xDDFFFFFF), modifier = Modifier.size(14.dp))
        Text(text, color = if (active) palette.accent else Color(0xEEFFFFFF), fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun ArtworkBlock(
    coverUrl: String?,
    isPlaying: Boolean,
    vinylMode: Boolean,
    accent: Color,
    size: androidx.compose.ui.unit.Dp
) {
    if (vinylMode) {
        VinylDiscView(coverUrl = coverUrl, isPlaying = isPlaying, discSize = size, accentColor = accent)
    } else if (!coverUrl.isNullOrBlank()) {
        CodaAsyncCover(
            url = coverUrl,
            cornerRadius = 24.dp,
            showBorder = true,
            modifier = Modifier
                .size(size)
                .shadow(28.dp, RoundedCornerShape(24.dp), ambientColor = Color.Black, spotColor = Color.Black)
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xFF1F1F2C))
                .border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(24.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.MusicNote, null, tint = Color(0x88FFFFFF), modifier = Modifier.size(64.dp))
        }
    }
}

@Composable
private fun LyricPanel(
    ui: com.coda.android.core.player.PlayerUiState,
    livePosMs: Long,
    activeIndex: Int,
    wideMode: Boolean,
    showTranslation: Boolean,
    showRomanization: Boolean,
    onToggleTranslation: () -> Unit,
    onToggleRomanization: () -> Unit,
    onOffsetDelta: (Long) -> Unit,
    onSeekLine: (Long) -> Unit,
    onTapBlank: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalCodaPalette.current
    val listState = rememberLazyListState()

    LaunchedEffect(activeIndex) {
        if (activeIndex >= 0 && activeIndex < ui.lyrics.size) {
            listState.animateScrollToItem((activeIndex - 3).coerceAtLeast(0))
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
                contentPadding = PaddingValues(vertical = 128.dp, horizontal = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                    .drawWithContent {
                        drawContent()
                        // 上下 14% 柔和渐隐遮罩（消除歌词顶底硬切，对齐鸿蒙与 NeriPlayer）
                        drawRect(
                            brush = Brush.verticalGradient(
                                0.0f to Color.Transparent,
                                0.14f to Color.Black,
                                0.86f to Color.Black,
                                1.0f to Color.Transparent
                            ),
                            blendMode = BlendMode.DstIn
                        )
                    }
            ) {
                itemsIndexed(ui.lyrics, key = { idx, line -> "${line.startMs}:$idx" }) { idx, line ->
                    val active = idx == activeIndex
                    val dist = kotlin.math.abs(idx - activeIndex)
                    val dimAlpha = when {
                        active -> 1f
                        dist == 1 -> 0.56f
                        dist == 2 -> 0.38f
                        else -> 0.24f
                    }
                    val fontSize by animateFloatAsState(
                        targetValue = if (active) (if (wideMode) 28f else 25f) else (if (wideMode) 20f else 18f),
                        animationSpec = tween(220),
                        label = "lyricSize"
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSeekLine(line.startMs) }
                            .padding(vertical = 2.dp),
                        horizontalAlignment = if (wideMode) Alignment.Start else Alignment.CenterHorizontally
                    ) {
                        if (active && line.words.isNotEmpty()) {
                            val annotated = buildAnnotatedString {
                                for (w in line.words) {
                                    val start = length
                                    append(w.text)
                                    val end = length
                                    val wEnd = w.startMs + w.durationMs.coerceAtLeast(1L)
                                    val wordColor = when {
                                        livePosMs >= wEnd -> Color.White
                                        livePosMs >= w.startMs -> palette.accent
                                        else -> Color(0x88FFFFFF)
                                    }
                                    addStyle(SpanStyle(color = wordColor, fontWeight = FontWeight.Bold), start, end)
                                }
                            }
                            Text(
                                text = annotated,
                                fontSize = fontSize.sp,
                                lineHeight = (fontSize + 9f).sp,
                                textAlign = if (wideMode) TextAlign.Start else TextAlign.Center
                            )
                        } else {
                            Text(
                                text = line.text,
                                color = Color.White.copy(alpha = dimAlpha),
                                fontSize = fontSize.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                lineHeight = (fontSize + 9f).sp,
                                textAlign = if (wideMode) TextAlign.Start else TextAlign.Center
                            )
                        }
                        if (showTranslation && !line.translation.isNullOrBlank()) {
                            Text(
                                text = line.translation,
                                color = Color.White.copy(alpha = if (active) 0.78f else dimAlpha * 0.65f),
                                fontSize = if (active) 14.sp else 12.sp,
                                textAlign = if (wideMode) TextAlign.Start else TextAlign.Center,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                        if (showRomanization && !line.romanization.isNullOrBlank()) {
                            Text(
                                text = line.romanization,
                                color = Color.White.copy(alpha = if (active) 0.60f else dimAlpha * 0.45f),
                                fontSize = 11.sp,
                                textAlign = if (wideMode) TextAlign.Start else TextAlign.Center,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                    }
                }
            }

            // 悬浮歌词工具胶囊（1:1 对齐鸿蒙截图 9：`[-0.1  0.0s  +0.1]  [译]  [音]`）
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 18.dp, bottom = 12.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0x40000000))
                    .border(0.6.dp, Color(0x28FFFFFF), RoundedCornerShape(18.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("-0.1", color = Color(0xDDFFFFFF), fontSize = 11.sp, modifier = Modifier.clickable { onOffsetDelta(-100L) })
                Text("${String.format("%.1f", ui.lyricOffsetMs / 1000f)}s", color = Color(0xAAFFFFFF), fontSize = 11.sp)
                Text("+0.1", color = Color(0xDDFFFFFF), fontSize = 11.sp, modifier = Modifier.clickable { onOffsetDelta(100L) })
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (showTranslation) palette.accent else Color(0x24FFFFFF))
                        .clickable { onToggleTranslation() },
                    contentAlignment = Alignment.Center
                ) {
                    Text("译", color = if (showTranslation) palette.accentTextOn else Color(0xCCFFFFFF), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (showRomanization) palette.accent else Color(0x24FFFFFF))
                        .clickable { onToggleRomanization() },
                    contentAlignment = Alignment.Center
                ) {
                    Text("音", color = if (showRomanization) palette.accentTextOn else Color(0xCCFFFFFF), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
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
