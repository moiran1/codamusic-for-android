package com.coda.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.coda.android.core.model.Song
import com.coda.android.core.model.SongComment
import com.coda.android.core.model.SourceSelectionMode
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
import com.coda.android.ui.components.SourceSwitcherModal
import com.coda.android.ui.components.VinylDiscView
import com.coda.android.ui.components.platformDisplayLabel
import com.coda.android.ui.theme.LocalCodaPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun NowPlayingSheet(
    runtime: AppRuntime,
    isWideScreen: Boolean,
    onOpenArtist: (DetailRouteTarget) -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalCodaPalette.current
    val scope = rememberCoroutineScope()
    val ui by runtime.player.uiState.collectAsState()
    val progress by runtime.player.progressState.collectAsState()
    val vinylMode by runtime.vinylModeEnabled.collectAsState()
    val visualizerEnabled by runtime.visualizerEnabled.collectAsState()
    val fluidBgEnabled by runtime.fluidBgEnabled.collectAsState()
    val showVolumeSlider by runtime.showVolumeSlider.collectAsState()
    val fadeDurationMs by runtime.fadeDurationMs.collectAsState()
    val lyricFontScale by runtime.lyricFontScale.collectAsState()
    val likedSongs by runtime.likedSongs.collectAsState()
    val downloadedTracks by runtime.downloadedTracks.collectAsState()
    val song = ui.currentSong

    var showPortraitLyrics by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var showSourceSwitcher by remember { mutableStateOf(false) }
    var showQualityDialog by remember { mutableStateOf(false) }
    var showTimerModal by remember { mutableStateOf(false) }
    var showSettingsModal by remember { mutableStateOf(false) }
    var settingsTab by remember { mutableIntStateOf(0) }
    var showCommentsModal by remember { mutableStateOf(false) }
    var showSimilarModal by remember { mutableStateOf(false) }
    var showArtistPicker by remember { mutableStateOf(false) }
    var showTranslation by remember { mutableStateOf(true) }
    var showRomanization by remember { mutableStateOf(false) }
    var isSeeking by remember { mutableStateOf(false) }
    var seekPreviewMs by remember { mutableFloatStateOf(0f) }

    // 评论 / 相似状态
    var commentsLoading by remember { mutableStateOf(false) }
    var hotComments by remember { mutableStateOf<List<SongComment>>(emptyList()) }
    var latestComments by remember { mutableStateOf<List<SongComment>>(emptyList()) }
    var similarLoading by remember { mutableStateOf(false) }
    var similarSongs by remember { mutableStateOf<List<Song>>(emptyList()) }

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

    fun openComments() {
        if (song == null) return
        showCommentsModal = true
        commentsLoading = true
        hotComments = emptyList()
        latestComments = emptyList()
        scope.launch {
            val p = runtime.pluginManager.getPlatform(song.provider)
            if (p != null) {
                runCatching { p.getComments(song, 30) }.onSuccess { (hot, latest) ->
                    hotComments = hot
                    latestComments = latest
                }
            }
            commentsLoading = false
        }
    }

    fun openSimilar() {
        if (song == null) return
        showSimilarModal = true
        similarLoading = true
        similarSongs = emptyList()
        scope.launch {
            val p = runtime.pluginManager.getPlatform(song.provider)
            val list = if (p != null) {
                runCatching { p.getSimilarSongs(song, 20) }.getOrDefault(emptyList())
            } else emptyList()
            similarSongs = if (list.isNotEmpty()) list else {
                val firstArtist = song.artistText.substringBefore(" /")
                if (firstArtist.isNotBlank() && p != null && p.canSearch()) {
                    runCatching { p.searchSongs(firstArtist, 15) }.getOrDefault(emptyList())
                        .filterNot { it.stableKey == song.stableKey }
                } else emptyList()
            }
            similarLoading = false
        }
    }

    fun openArtistTap() {
        if (song == null || song.artists.isEmpty()) return
        if (song.artists.size == 1) {
            val first = song.artists.first()
            onOpenArtist(DetailRouteTarget.ArtistTarget(Artist(first.id ?: "", song.provider, first.name, coverUrl = first.coverUrl)))
        } else {
            showArtistPicker = true
        }
    }

    fun openSourceSwitcher() {
        if (song == null) return
        showSourceSwitcher = true
    }

    BackHandler {
        when {
            showArtistPicker -> showArtistPicker = false
            showSettingsModal -> showSettingsModal = false
            showCommentsModal -> showCommentsModal = false
            showSimilarModal -> showSimilarModal = false
            showTimerModal -> showTimerModal = false
            showQueue -> showQueue = false
            showSourceSwitcher -> showSourceSwitcher = false
            showQualityDialog -> showQualityDialog = false
            else -> onClose()
        }
    }

    val isPlaying = ui.status == PlaybackStatus.PLAYING
    val liked = song != null && likedSongs.any { it.stableKey == song.stableKey }
    val downloaded = song != null && downloadedTracks.any { it.song.stableKey == song.stableKey }
    val timerActive = ui.sleepRemainingSec > 0 || ui.sleepAfterTrack
    val timerLabel = when {
        ui.sleepAfterTrack -> "播完"
        ui.sleepRemainingSec > 0 -> "${(ui.sleepRemainingSec + 59) / 60}分"
        else -> "定时"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .offset { IntOffset(0, animatedOffsetY.roundToInt().coerceAtLeast(0)) }
            .background(Color(0xFF09090E))
    ) {
        if (fluidBgEnabled) {
            FluidAmbientBackground(
                coverUrl = song?.coverUrl,
                accent = palette.accent,
                animate = isPlaying
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // 顶部栏（对齐鸿蒙截图 9/10，支持下拉收起）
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
                            .clickable { openSourceSwitcher() }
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
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("队列", color = Color(0xEEFFFFFF), fontSize = 12.sp, modifier = Modifier.clickable { showQueue = true })
                        Text("评论", color = Color(0xEEFFFFFF), fontSize = 12.sp, modifier = Modifier.clickable { openComments() })
                        Text("相似", color = Color(0xEEFFFFFF), fontSize = 12.sp, modifier = Modifier.clickable { openSimilar() })
                        Icon(
                            Icons.Rounded.Settings,
                            "设置",
                            tint = Color(0xEEFFFFFF),
                            modifier = Modifier.size(16.dp).clickable { showSettingsModal = true }
                        )
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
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
                                .clickable { showSettingsModal = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Settings, "播放页设置", tint = Color.White, modifier = Modifier.size(17.dp))
                        }
                    }
                }
            }

            if (isWideScreen) {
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
                        Crossfade(targetState = song?.coverUrl, animationSpec = tween(360), label = "coverWide") { url ->
                            ArtworkBlock(url, isPlaying, vinylMode, palette.accent, 248.dp)
                        }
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
                                modifier = Modifier.clickable(enabled = song != null && song.artists.isNotEmpty()) { openArtistTap() }
                            )
                        }
                        if (visualizerEnabled) {
                            AudioWaveformVisualizer(isPlaying, palette.accent, Modifier.width(156.dp), barCount = 24)
                        }
                    }

                    LyricPanel(
                        ui = ui,
                        livePosMs = livePosMs + ui.lyricOffsetMs,
                        activeIndex = activeLyricIdx,
                        wideMode = true,
                        fontScale = lyricFontScale,
                        showTranslation = showTranslation,
                        showRomanization = showRomanization,
                        onToggleTranslation = { showTranslation = !showTranslation },
                        onToggleRomanization = { showRomanization = !showRomanization },
                        onOffsetDelta = { runtime.player.adjustLyricOffset(it) },
                        onSeekLine = { runtime.player.seekTo(it) },
                        onRetryLyrics = { runtime.player.retryLoadLyrics() },
                        onTapBlank = {},
                        modifier = Modifier.weight(0.56f).fillMaxHeight()
                    )
                }
            } else {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (!showPortraitLyrics) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            modifier = Modifier.padding(horizontal = 24.dp)
                        ) {
                            Box(modifier = Modifier.clickable { showPortraitLyrics = true }) {
                                Crossfade(targetState = song?.coverUrl, animationSpec = tween(360), label = "coverPort") { url ->
                                    ArtworkBlock(url, isPlaying, vinylMode, palette.accent, 260.dp)
                                }
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                                    modifier = Modifier.clickable(enabled = song != null && song.artists.isNotEmpty()) { openArtistTap() }
                                )
                            }
                            if (visualizerEnabled) {
                                AudioWaveformVisualizer(isPlaying, palette.accent, Modifier.width(148.dp), barCount = 22)
                            }
                        }
                    } else {
                        LyricPanel(
                            ui = ui,
                            livePosMs = livePosMs + ui.lyricOffsetMs,
                            activeIndex = activeLyricIdx,
                            wideMode = false,
                            fontScale = lyricFontScale,
                            showTranslation = showTranslation,
                            showRomanization = showRomanization,
                            onToggleTranslation = { showTranslation = !showTranslation },
                            onToggleRomanization = { showRomanization = !showRomanization },
                            onOffsetDelta = { runtime.player.adjustLyricOffset(it) },
                            onSeekLine = { runtime.player.seekTo(it) },
                            onRetryLyrics = { runtime.player.retryLoadLyrics() },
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

                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GlassCircleBtn(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (liked) palette.accent else Color(0xE0FFFFFF)) {
                                if (song != null) runtime.toggleLike(song)
                            }
                            GlassCircleBtn(Icons.Rounded.Block, Color(0xCCFFFFFF)) { if (song != null) runtime.toggleDislike(song) }
                            GlassCircleBtn(Icons.Rounded.Add, Color(0xE0FFFFFF)) { if (song != null) runtime.openPlaylistPicker(song) }
                            GlassPillBtn(
                                Icons.Rounded.Tune,
                                if (ui.playbackSpeed != 1f) "${ui.desiredQuality.label.substringBefore(" ")} · ${ui.playbackSpeed}x"
                                else ui.desiredQuality.label.substringBefore(" ")
                            ) { showQualityDialog = true }
                            GlassPillBtn(Icons.Rounded.SwapHoriz, "换源") { openSourceSwitcher() }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = playModeIcon(ui.playMode),
                                contentDescription = ui.playMode.label,
                                tint = if (ui.playMode == PlayMode.SEQUENTIAL) Color(0xCCFFFFFF) else palette.accent,
                                modifier = Modifier.size(28.dp).clip(CircleShape).clickable { runtime.player.cyclePlayMode() }.padding(3.dp)
                            )
                            Icon(Icons.Rounded.SkipPrevious, "上一首", tint = Color.White, modifier = Modifier.size(34.dp).clip(CircleShape).clickable { runtime.player.previous() })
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
                                        if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        null,
                                        tint = Color(0xFF111116),
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }
                            Icon(Icons.Rounded.SkipNext, "下一首", tint = Color.White, modifier = Modifier.size(34.dp).clip(CircleShape).clickable { runtime.player.next() })
                            Icon(Icons.Rounded.QueueMusic, "队列", tint = Color(0xCCFFFFFF), modifier = Modifier.size(28.dp).clip(CircleShape).clickable { showQueue = true }.padding(3.dp))
                        }

                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (showVolumeSlider) {
                                Icon(Icons.Rounded.VolumeUp, null, tint = Color(0xCCFFFFFF), modifier = Modifier.size(16.dp))
                                Slider(
                                    value = ui.volume,
                                    valueRange = 0f..1f,
                                    onValueChange = { runtime.player.setVolume(it) },
                                    colors = SliderDefaults.colors(
                                        thumbColor = Color.White,
                                        activeTrackColor = palette.accent,
                                        inactiveTrackColor = Color(0x40FFFFFF)
                                    ),
                                    modifier = Modifier.width(88.dp).padding(horizontal = 4.dp)
                                )
                            }
                            GlassPillBtn(
                                icon = if (downloaded) Icons.Rounded.CheckCircle else Icons.Rounded.Download,
                                text = if (downloaded) "已下" else "下载",
                                active = downloaded
                            ) { if (song != null) runtime.downloadSong(song) }
                            Spacer(Modifier.width(6.dp))
                            GlassPillBtn(Icons.Rounded.Timer, timerLabel, active = timerActive) { showTimerModal = true }
                        }
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 10.dp)) {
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
                        Icon(Icons.Rounded.SkipPrevious, "上一首", tint = Color.White, modifier = Modifier.size(38.dp).clip(CircleShape).clickable { runtime.player.previous() })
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
                                Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = Color(0xFF111116), modifier = Modifier.size(36.dp))
                            }
                        }
                        Icon(Icons.Rounded.SkipNext, "下一首", tint = Color.White, modifier = Modifier.size(38.dp).clip(CircleShape).clickable { runtime.player.next() })
                        Icon(Icons.Rounded.QueueMusic, "队列", tint = Color(0xDDFFFFFF), modifier = Modifier.size(30.dp).clip(CircleShape).clickable { showQueue = true }.padding(3.dp))
                    }

                    Spacer(Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GlassCircleBtn(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (liked) palette.accent else Color(0xE0FFFFFF)) {
                            if (song != null) runtime.toggleLike(song)
                        }
                        GlassCircleBtn(Icons.Rounded.Block, Color(0xCCFFFFFF)) { if (song != null) runtime.toggleDislike(song) }
                        GlassCircleBtn(Icons.Rounded.Add, Color(0xE0FFFFFF)) { if (song != null) runtime.openPlaylistPicker(song) }
                        GlassPillBtn(Icons.Rounded.ChatBubbleOutline, "评论") { openComments() }
                        GlassPillBtn(Icons.Rounded.AutoAwesome, "相似") { openSimilar() }
                        GlassPillBtn(if (downloaded) Icons.Rounded.CheckCircle else Icons.Rounded.Download, if (downloaded) "已下" else "下载", active = downloaded) {
                            if (song != null) runtime.downloadSong(song)
                        }
                        GlassPillBtn(Icons.Rounded.Timer, timerLabel, active = timerActive) { showTimerModal = true }
                        GlassPillBtn(Icons.Rounded.Tune, ui.desiredQuality.label.substringBefore(" ")) { showQualityDialog = true }
                        GlassPillBtn(Icons.Rounded.SwapHoriz, "换源") { openSourceSwitcher() }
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
                onMoveItem = { from, to -> runtime.player.moveQueueItem(from, to) },
                onClearQueue = {
                    runtime.player.clearQueue()
                    showQueue = false
                },
                onDismiss = { showQueue = false }
            )
        }

        if (showQualityDialog) {
            CenteredModalContainer(title = "音质、音源与倍速", onDismiss = { showQualityDialog = false }) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("期望音质（切换立即生效）", color = palette.textSecondary, fontSize = 11.sp)
                    AudioQuality.entries.forEach { q ->
                        val active = ui.desiredQuality == q
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (active) palette.accentSoft else palette.surfaceElevated)
                                .border(0.8.dp, if (active) palette.accentBorder else palette.hairline, RoundedCornerShape(12.dp))
                                .clickable {
                                    runtime.setDesiredQualityAndReload(q)
                                    runtime.showToast("已切换音质：${q.label}")
                                    showQualityDialog = false
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(q.label, color = if (active) palette.accent else palette.textPrimary, fontSize = 13.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                            Spacer(Modifier.weight(1f))
                            if (active) Text("当前", color = palette.accent, fontSize = 11.sp)
                        }
                    }
                    Text("音源解析模式", color = palette.textSecondary, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        SourceSelectionMode.entries.forEach { mode ->
                            val active = ui.sourceMode == mode
                            Box(
                                modifier = Modifier
                                    .weight(1f).height(32.dp).clip(RoundedCornerShape(10.dp))
                                    .background(if (active) palette.accentSoft else palette.surfaceElevated)
                                    .border(0.6.dp, if (active) palette.accentBorder else palette.hairline, RoundedCornerShape(10.dp))
                                    .clickable {
                                        runtime.setSourceMode(mode)
                                        runtime.showToast("音源模式：${mode.label}")
                                    },
                                contentAlignment = Alignment.Center
                            ) { Text(mode.label, color = if (active) palette.accent else palette.textSecondary, fontSize = 11.sp) }
                        }
                    }
                    Text("播放倍速：${ui.playbackSpeed}x", color = palette.textSecondary, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { sp ->
                            val active = ui.playbackSpeed == sp
                            Box(
                                modifier = Modifier
                                    .weight(1f).height(30.dp).clip(RoundedCornerShape(10.dp))
                                    .background(if (active) palette.accentSoft else palette.surfaceElevated)
                                    .border(0.6.dp, if (active) palette.accentBorder else palette.hairline, RoundedCornerShape(10.dp))
                                    .clickable { runtime.player.setPlaybackSpeed(sp) },
                                contentAlignment = Alignment.Center
                            ) { Text("${sp}x", color = if (active) palette.accent else palette.textSecondary, fontSize = 11.sp) }
                        }
                    }
                }
            }
        }

        if (showTimerModal) {
            CenteredModalContainer(title = "睡眠定时", onDismiss = { showTimerModal = false }) {
                val options = listOf(0 to "关闭定时", 15 to "15 分钟后", 30 to "30 分钟后", 45 to "45 分钟后", 60 to "60 分钟后")
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    options.forEach { (mins, label) ->
                        val active = if (mins == 0) !timerActive else (!ui.sleepAfterTrack && (ui.sleepRemainingSec + 59) / 60 == mins)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (active) palette.accentSoft else palette.surfaceElevated)
                                .border(0.8.dp, if (active) palette.accentBorder else palette.hairline, RoundedCornerShape(12.dp))
                                .clickable {
                                    runtime.player.setSleepTimerMinutes(mins)
                                    runtime.showToast(if (mins == 0) "已关闭睡眠定时" else "将在 $mins 分钟后暂停播放")
                                    showTimerModal = false
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(label, color = if (active) palette.accent else palette.textPrimary, fontSize = 14.sp)
                            Spacer(Modifier.weight(1f))
                            if (active && mins > 0) Text(formatMs(ui.sleepRemainingSec * 1000L), color = palette.accent, fontSize = 12.sp)
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (ui.sleepAfterTrack) palette.accentSoft else palette.surfaceElevated)
                            .border(0.8.dp, if (ui.sleepAfterTrack) palette.accentBorder else palette.hairline, RoundedCornerShape(12.dp))
                            .clickable {
                                runtime.player.setSleepAfterCurrentTrack()
                                runtime.showToast("将在播完当前歌曲后暂停")
                                showTimerModal = false
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Text("播完当前歌曲后停止", color = if (ui.sleepAfterTrack) palette.accent else palette.textPrimary, fontSize = 14.sp)
                    }
                }
            }
        }

        if (showSettingsModal) {
            CenteredModalContainer(title = "播放页设置", onDismiss = { showSettingsModal = false }) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("界面与播放", "歌词设置").forEachIndexed { idx, title ->
                        val active = settingsTab == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (active) palette.accentSoft else palette.surfaceElevated)
                                .border(0.8.dp, if (active) palette.accentBorder else palette.hairline, RoundedCornerShape(12.dp))
                                .clickable { settingsTab = idx },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(title, color = if (active) palette.accent else palette.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
                if (settingsTab == 0) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ModalSwitch("黑胶唱片模式", vinylMode) { runtime.setVinylModeEnabled(it) }
                        ModalSwitch("音乐频谱波形", visualizerEnabled) { runtime.setVisualizerEnabled(it) }
                        Text("切歌淡入淡出：${fadeDurationMs / 1000}s", color = palette.textSecondary, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf(0L to "关闭", 2000L to "2 秒", 4000L to "4 秒").forEach { (ms, lbl) ->
                                val active = fadeDurationMs == ms
                                Box(
                                    modifier = Modifier
                                        .weight(1f).height(32.dp).clip(RoundedCornerShape(12.dp))
                                        .background(if (active) palette.accentSoft else palette.surfaceElevated)
                                        .border(0.6.dp, if (active) palette.accentBorder else palette.hairline, RoundedCornerShape(12.dp))
                                        .clickable { runtime.setFadeDurationMs(ms) },
                                    contentAlignment = Alignment.Center
                                ) { Text(lbl, color = if (active) palette.accent else palette.textSecondary, fontSize = 12.sp) }
                            }
                        }
                        Text("播放倍速：${ui.playbackSpeed}x", color = palette.textSecondary, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { sp ->
                                val active = ui.playbackSpeed == sp
                                Box(
                                    modifier = Modifier
                                        .weight(1f).height(30.dp).clip(RoundedCornerShape(10.dp))
                                        .background(if (active) palette.accentSoft else palette.surfaceElevated)
                                        .border(0.6.dp, if (active) palette.accentBorder else palette.hairline, RoundedCornerShape(10.dp))
                                        .clickable { runtime.player.setPlaybackSpeed(sp) },
                                    contentAlignment = Alignment.Center
                                ) { Text("${sp}x", color = if (active) palette.accent else palette.textSecondary, fontSize = 11.sp) }
                            }
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("歌词字号缩放：${(lyricFontScale * 100).roundToInt()}%", color = palette.textPrimary, fontSize = 13.sp)
                        Slider(
                            value = lyricFontScale,
                            valueRange = 0.75f..1.45f,
                            onValueChange = { runtime.setLyricFontScale(it) },
                            colors = SliderDefaults.colors(thumbColor = palette.accent, activeTrackColor = palette.accent)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Text("偏移：${String.format("%.1f", ui.lyricOffsetMs / 1000f)}s", color = palette.textSecondary, fontSize = 12.sp, modifier = Modifier.weight(1f).align(Alignment.CenterVertically))
                            Text("-0.1s", color = palette.accent, fontSize = 12.sp, modifier = Modifier.clickable { runtime.player.adjustLyricOffset(-100L) }.padding(6.dp))
                            Text("归零", color = palette.textPrimary, fontSize = 12.sp, modifier = Modifier.clickable { runtime.player.resetLyricOffset() }.padding(6.dp))
                            Text("+0.1s", color = palette.accent, fontSize = 12.sp, modifier = Modifier.clickable { runtime.player.adjustLyricOffset(100L) }.padding(6.dp))
                        }
                        ModalSwitch("显示译文歌词", showTranslation) { showTranslation = it }
                        ModalSwitch("显示罗马音", showRomanization) { showRomanization = it }
                    }
                }
            }
        }

        if (showCommentsModal) {
            CenteredModalContainer(title = "歌曲评论", onDismiss = { showCommentsModal = false }) {
                if (commentsLoading) {
                    Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = palette.accent)
                    }
                } else if (hotComments.isEmpty() && latestComments.isEmpty()) {
                    Text("当前平台暂无评论或不支持评论接口", color = palette.textMuted, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (hotComments.isNotEmpty()) {
                            item { Text("精彩评论", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                            itemsIndexed(hotComments, key = { idx, c -> "hot:${c.id}:$idx" }) { _, c -> CommentItemRow(c) }
                        }
                        if (latestComments.isNotEmpty()) {
                            item { Text("最新评论", color = palette.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                            itemsIndexed(latestComments, key = { idx, c -> "new:${c.id}:$idx" }) { _, c -> CommentItemRow(c) }
                        }
                    }
                }
            }
        }

        if (showSimilarModal) {
            CenteredModalContainer(
                title = "相似歌曲推荐",
                onDismiss = { showSimilarModal = false },
                trailing = {
                    if (similarSongs.isNotEmpty()) {
                        Text(
                            "全部加入队列",
                            color = palette.accent,
                            fontSize = 12.sp,
                            modifier = Modifier.clickable {
                                similarSongs.forEach { runtime.player.appendToQueue(it) }
                                runtime.showToast("已将 ${similarSongs.size} 首相似歌曲加入队列")
                                showSimilarModal = false
                            }.padding(4.dp)
                        )
                    }
                }
            ) {
                if (similarLoading) {
                    Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = palette.accent)
                    }
                } else if (similarSongs.isEmpty()) {
                    Text("暂无相似歌曲推荐", color = palette.textMuted, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(similarSongs) { idx, s ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.surfaceElevated)
                                    .clickable {
                                        runtime.player.playQueue(similarSongs, idx)
                                        showSimilarModal = false
                                    }
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CodaAsyncCover(s.coverUrl, cornerRadius = 8.dp, modifier = Modifier.size(40.dp))
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(s.title, color = palette.textPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${s.artistText} · ${platformDisplayLabel(s.provider)}", color = palette.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showArtistPicker && song != null) {
            CenteredModalContainer(title = "选择要查看的歌手", onDismiss = { showArtistPicker = false }) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    song.artists.forEach { credit ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.surfaceElevated)
                                .clickable {
                                    showArtistPicker = false
                                    onOpenArtist(DetailRouteTarget.ArtistTarget(Artist(credit.id ?: "", song.provider, credit.name, coverUrl = credit.coverUrl)))
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            Text(credit.name, color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }

        if (showSourceSwitcher && song != null) {
            SourceSwitcherModal(
                runtime = runtime,
                currentSong = song,
                activeSourceLabel = ui.activeSourceLabel,
                desiredQuality = ui.desiredQuality,
                onDismiss = { showSourceSwitcher = false }
            )
        }
    }
}

@Composable
private fun ModalSwitch(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val palette = LocalCodaPalette.current
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = palette.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = palette.accent, checkedThumbColor = Color.White)
        )
    }
}

@Composable
private fun CommentItemRow(c: SongComment) {
    val palette = LocalCodaPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.surfaceElevated)
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        CodaAsyncCover(c.avatarUrl, isCircle = true, modifier = Modifier.size(34.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(c.author, color = palette.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (c.likedCount > 0) Text("♥ ${c.likedCount}", color = palette.textMuted, fontSize = 10.sp)
            }
            Text(c.content, color = palette.textPrimary, fontSize = 13.sp, lineHeight = 18.sp)
            if (c.timeText.isNotBlank()) Text(c.timeText, color = palette.textMuted, fontSize = 10.sp)
        }
    }
}

private fun playModeIcon(mode: PlayMode) = when (mode) {
    PlayMode.SEQUENTIAL -> Icons.Rounded.Repeat
    PlayMode.SHUFFLE -> Icons.Rounded.Shuffle
    PlayMode.SINGLE -> Icons.Rounded.RepeatOne
}

@Composable
private fun GlassCircleBtn(icon: ImageVector, tint: Color, onClick: () -> Unit) {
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
private fun GlassPillBtn(icon: ImageVector?, text: String, active: Boolean = false, onClick: () -> Unit) {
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
private fun ArtworkBlock(coverUrl: String?, isPlaying: Boolean, vinylMode: Boolean, accent: Color, size: androidx.compose.ui.unit.Dp) {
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
    fontScale: Float,
    showTranslation: Boolean,
    showRomanization: Boolean,
    onToggleTranslation: () -> Unit,
    onToggleRomanization: () -> Unit,
    onOffsetDelta: (Long) -> Unit,
    onSeekLine: (Long) -> Unit,
    onRetryLyrics: () -> Unit = {},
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
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("暂无同步歌词", color = Color(0x99FFFFFF), fontSize = 15.sp)
                    Text(
                        "重新匹配歌词",
                        color = palette.accent,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0x28FFFFFF))
                            .clickable { onRetryLyrics() }
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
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
                    val baseSize = if (active) (if (wideMode) 27f else 24f) else (if (wideMode) 19f else 17f)
                    val fontSize by animateFloatAsState(
                        targetValue = baseSize * fontScale,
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
                                fontSize = (if (active) 14f else 12f).times(fontScale).sp,
                                textAlign = if (wideMode) TextAlign.Start else TextAlign.Center,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                        if (showRomanization && !line.romanization.isNullOrBlank()) {
                            Text(
                                text = line.romanization,
                                color = Color.White.copy(alpha = if (active) 0.60f else dimAlpha * 0.45f),
                                fontSize = (11f * fontScale).sp,
                                textAlign = if (wideMode) TextAlign.Start else TextAlign.Center,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                    }
                }
            }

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
