package com.coda.android.core.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.coda.android.core.model.AudioQuality
import com.coda.android.core.model.PlayMode
import com.coda.android.core.model.PlaybackStatus
import com.coda.android.core.model.Song
import com.coda.android.core.model.TimedLyricLine
import com.coda.android.core.plugins.PluginManager
import com.coda.android.core.plugins.ResolvedAudioStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

private const val RESOLVED_CACHE_TTL_MS = 15L * 60L * 1000L

data class PlayerUiState(
    val status: PlaybackStatus = PlaybackStatus.IDLE,
    val currentSong: Song? = null,
    val queue: List<Song> = emptyList(),
    val currentIndex: Int = -1,
    val playMode: PlayMode = PlayMode.SEQUENTIAL,
    val durationMs: Long = 0L,
    val desiredQuality: AudioQuality = AudioQuality.LOSSLESS,
    val activeSourceLabel: String = "",
    val lyrics: List<TimedLyricLine> = emptyList(),
    val lyricOffsetMs: Long = 0L,
    val isBuffering: Boolean = false,
    val errorMessage: String = "",
    val playbackSpeed: Float = 1f,
    val volume: Float = 1f,
    val fadeDurationMs: Long = 2000L,
    val sleepRemainingSec: Int = 0,
    val sleepAfterTrack: Boolean = false
)

data class PlayerProgressState(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val wallClockMs: Long = System.currentTimeMillis()
)

private data class CachedResolvedStream(
    val stream: ResolvedAudioStream,
    val savedAtMs: Long
)

@OptIn(UnstableApi::class)
class PlayerController(
    private val context: Context,
    private val pluginManager: PluginManager,
    private val cacheManager: AudioCacheManager,
    private val resolveLocalDownload: (String) -> File? = { null },
    private val onTrackStarted: (Song) -> Unit,
    private val onTrackPlayedMs: (Song, Long) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private val _progressState = MutableStateFlow(PlayerProgressState())
    val progressState: StateFlow<PlayerProgressState> = _progressState.asStateFlow()

    private var exoPlayer: ExoPlayer? = null
    private var progressJob: Job? = null
    private var prefetchJob: Job? = null
    private var fadeJob: Job? = null
    private var sleepJob: Job? = null
    private var serviceStarted = false

    private var loadGeneration = 0
    private val failedLabels = mutableSetOf<String>()
    private val resolvedCache = ConcurrentHashMap<String, CachedResolvedStream>()
    private var lastSeekAtMs = 0L
    private var currentListenAccumMs = 0L
    private var lastListenTickWallMs = 0L
    private var targetVolume = 1f
    private var isAutoFetchingMore = false

    var onNeedMoreAutoTracks: (suspend () -> List<Song>)? = null

    /**
     * 提供全局唯一 ExoPlayer 实例（同时供 PlaybackService ForwardingPlayer 绑定系统媒控/锁屏/蓝牙）。
     */
    fun getOrCreateExoPlayer(): ExoPlayer {
        exoPlayer?.let { return it }
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 60_000, 1_000, 2_000)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        val p = ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        val buffering = playbackState == Player.STATE_BUFFERING
                        val dur = duration.takeIf { it > 0 } ?: _uiState.value.durationMs
                        when (playbackState) {
                            Player.STATE_ENDED -> {
                                flushListenTime()
                                if (_uiState.value.sleepAfterTrack) {
                                    clearSleepTimer()
                                    pause()
                                    _uiState.update { it.copy(status = PlaybackStatus.PAUSED, isBuffering = false) }
                                } else {
                                    next(fromAuto = true)
                                }
                            }
                            Player.STATE_BUFFERING -> _uiState.update { it.copy(isBuffering = true, durationMs = dur) }
                            Player.STATE_READY -> _uiState.update {
                                it.copy(
                                    isBuffering = false,
                                    durationMs = dur,
                                    status = if (playWhenReady) PlaybackStatus.PLAYING else PlaybackStatus.PAUSED
                                )
                            }
                            else -> _uiState.update { it.copy(isBuffering = buffering) }
                        }
                        syncProgressNow()
                    }

                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        if (isPlaying) {
                            lastListenTickWallMs = System.currentTimeMillis()
                            _uiState.update { it.copy(status = PlaybackStatus.PLAYING, isBuffering = false, errorMessage = "") }
                            startProgressTicker()
                            scheduleNextTrackPrefetch()
                        } else {
                            flushListenTime()
                            val st = _uiState.value.status
                            if (st == PlaybackStatus.PLAYING) {
                                _uiState.update { it.copy(status = PlaybackStatus.PAUSED) }
                            }
                        }
                        syncProgressNow()
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        val label = _uiState.value.activeSourceLabel
                        pluginManager.log("player", "warn", "播放异常 [$label]: ${error.message}")
                        if (label.isNotEmpty() && label !in failedLabels && label != "本地离线") {
                            failedLabels.add(label)
                            retryNextSource()
                        } else {
                            _uiState.update {
                                it.copy(
                                    status = PlaybackStatus.ERROR,
                                    isBuffering = false,
                                    errorMessage = error.message ?: "播放失败"
                                )
                            }
                        }
                    }
                })
            }
        exoPlayer = p
        return p
    }

    private fun ensureServiceStarted() {
        if (serviceStarted) return
        serviceStarted = true
        runCatching {
            val intent = Intent(context, PlaybackService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }.onFailure {
            runCatching { context.startService(Intent(context, PlaybackService::class.java)) }
        }
    }

    private fun startProgressTicker() {
        if (progressJob?.isActive == true) return
        progressJob = scope.launch {
            while (true) {
                syncProgressNow()
                delay(250L)
            }
        }
    }

    private fun syncProgressNow() {
        val p = exoPlayer ?: return
        val now = System.currentTimeMillis()
        val pos = p.currentPosition.coerceAtLeast(0L)
        val dur = p.duration.takeIf { it > 0 } ?: _uiState.value.durationMs
        if (p.isPlaying && lastListenTickWallMs > 0L) {
            currentListenAccumMs += (now - lastListenTickWallMs).coerceIn(0L, 2000L)
            lastListenTickWallMs = now
        }
        _progressState.value = PlayerProgressState(pos, dur, now)
    }

    private fun flushListenTime() {
        val song = _uiState.value.currentSong ?: return
        val elapsed = currentListenAccumMs
        currentListenAccumMs = 0L
        lastListenTickWallMs = 0L
        if (elapsed >= 3_000L) {
            onTrackPlayedMs(song, elapsed)
        }
    }

    fun setQuality(quality: AudioQuality) {
        _uiState.update { it.copy(desiredQuality = quality) }
    }

    fun setFadeDurationMs(ms: Long) {
        _uiState.update { it.copy(fadeDurationMs = ms.coerceIn(0L, 6000L)) }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        exoPlayer?.setPlaybackSpeed(clamped)
        _uiState.update { it.copy(playbackSpeed = clamped) }
    }

    fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        targetVolume = clamped
        exoPlayer?.volume = clamped
        _uiState.update { it.copy(volume = clamped) }
    }

    fun setSleepTimerMinutes(minutes: Int) {
        sleepJob?.cancel()
        if (minutes <= 0) {
            _uiState.update { it.copy(sleepRemainingSec = 0, sleepAfterTrack = false) }
            return
        }
        val totalSec = minutes * 60
        _uiState.update { it.copy(sleepRemainingSec = totalSec, sleepAfterTrack = false) }
        sleepJob = scope.launch {
            var left = totalSec
            while (left > 0) {
                delay(1_000L)
                left -= 1
                _uiState.update { it.copy(sleepRemainingSec = left) }
            }
            exoPlayer?.pause()
            _uiState.update { it.copy(status = PlaybackStatus.PAUSED, sleepRemainingSec = 0) }
        }
    }

    fun setSleepAfterCurrentTrack() {
        sleepJob?.cancel()
        _uiState.update { it.copy(sleepRemainingSec = 0, sleepAfterTrack = true) }
    }

    fun clearSleepTimer() {
        sleepJob?.cancel()
        _uiState.update { it.copy(sleepRemainingSec = 0, sleepAfterTrack = false) }
    }

    fun adjustLyricOffset(deltaMs: Long) {
        _uiState.update { it.copy(lyricOffsetMs = (it.lyricOffsetMs + deltaMs).coerceIn(-10_000L, 10_000L)) }
    }

    fun resetLyricOffset() {
        _uiState.update { it.copy(lyricOffsetMs = 0L) }
    }

    fun cyclePlayMode() {
        _uiState.update { it.copy(playMode = it.playMode.next()) }
    }

    fun appendToQueue(song: Song) {
        val q = _uiState.value.queue
        if (q.none { it.stableKey == song.stableKey }) {
            _uiState.update { it.copy(queue = q + song) }
        }
    }

    fun playQueue(songs: List<Song>, startIndex: Int, autoRoamProvider: (suspend () -> List<Song>)? = null) {
        if (songs.isEmpty()) return
        onNeedMoreAutoTracks = autoRoamProvider
        flushListenTime()
        val idx = startIndex.coerceIn(0, songs.lastIndex)
        _uiState.update {
            it.copy(
                queue = songs,
                currentIndex = idx,
                currentSong = songs[idx]
            )
        }
        loadCurrent(resetFailed = true, startPositionMs = 0L)
    }

    fun playAt(index: Int) {
        val q = _uiState.value.queue
        if (index !in q.indices) return
        flushListenTime()
        _uiState.update { it.copy(currentIndex = index, currentSong = q[index]) }
        loadCurrent(resetFailed = true, startPositionMs = 0L)
    }

    fun removeFromQueue(index: Int) {
        val q = _uiState.value.queue.toMutableList()
        if (index !in q.indices) return
        q.removeAt(index)
        val cur = _uiState.value.currentIndex
        val nextIdx = when {
            q.isEmpty() -> -1
            index < cur -> cur - 1
            index == cur -> cur.coerceAtMost(q.lastIndex)
            else -> cur
        }
        _uiState.update { it.copy(queue = q, currentIndex = nextIdx, currentSong = q.getOrNull(nextIdx)) }
    }

    fun togglePlayPause() {
        val p = exoPlayer ?: getOrCreateExoPlayer()
        if (p.isPlaying) {
            p.pause()
        } else if (_uiState.value.status == PlaybackStatus.ERROR || p.playbackState == Player.STATE_IDLE) {
            loadCurrent(resetFailed = true, startPositionMs = _progressState.value.positionMs)
        } else {
            p.play()
        }
    }

    fun seekTo(positionMs: Long) {
        val now = System.currentTimeMillis()
        if (now - lastSeekAtMs < 100L) return
        lastSeekAtMs = now
        val dur = _uiState.value.durationMs
        val target = if (dur > 0L) positionMs.coerceIn(0L, dur) else positionMs.coerceAtLeast(0L)
        exoPlayer?.seekTo(target)
        _progressState.value = PlayerProgressState(target, dur, now)
    }

    fun next(fromAuto: Boolean = false) {
        val state = _uiState.value
        if (state.queue.isEmpty()) return
        if (!fromAuto) flushListenTime()
        val nextIdx = computeNextIndex(state, fromAuto)
        if (nextIdx < 0) return
        _uiState.update { it.copy(currentIndex = nextIdx, currentSong = state.queue[nextIdx]) }
        loadCurrent(resetFailed = true, startPositionMs = 0L)
        maybeFetchMoreAutoTracks(nextIdx)
    }

    fun previous() {
        val state = _uiState.value
        if (state.queue.isEmpty()) return
        flushListenTime()
        if (_progressState.value.positionMs > 4_000L) {
            seekTo(0L)
            return
        }
        val prevIdx = if (state.currentIndex <= 0) state.queue.lastIndex else state.currentIndex - 1
        _uiState.update { it.copy(currentIndex = prevIdx, currentSong = state.queue[prevIdx]) }
        loadCurrent(resetFailed = true, startPositionMs = 0L)
    }

    private fun computeNextIndex(state: PlayerUiState, fromAuto: Boolean): Int {
        if (state.queue.isEmpty()) return -1
        return when {
            fromAuto && state.playMode == PlayMode.SINGLE -> state.currentIndex
            state.playMode == PlayMode.SHUFFLE && state.queue.size > 1 -> {
                var r = Random.nextInt(state.queue.size)
                if (r == state.currentIndex) r = (r + 1) % state.queue.size
                r
            }
            else -> (state.currentIndex + 1) % state.queue.size
        }
    }

    private fun maybeFetchMoreAutoTracks(currentIdx: Int) {
        val cb = onNeedMoreAutoTracks ?: return
        val q = _uiState.value.queue
        if (isAutoFetchingMore || q.size - currentIdx > 2) return
        isAutoFetchingMore = true
        scope.launch {
            try {
                val more = cb()
                if (more.isNotEmpty()) {
                    _uiState.update { st ->
                        val existing = st.queue.map { it.stableKey }.toSet()
                        val filtered = more.filter { it.stableKey !in existing }
                        if (filtered.isEmpty()) st else st.copy(queue = st.queue + filtered)
                    }
                }
            } catch (_: Exception) {
            } finally {
                isAutoFetchingMore = false
            }
        }
    }

    private fun scheduleNextTrackPrefetch() {
        prefetchJob?.cancel()
        val state = _uiState.value
        val nextIdx = computeNextIndex(state, fromAuto = true)
        if (nextIdx < 0 || nextIdx == state.currentIndex) return
        val nextSong = state.queue.getOrNull(nextIdx) ?: return
        if (resolveLocalDownload(nextSong.stableKey)?.exists() == true) return
        val quality = state.desiredQuality
        val cacheKey = "${nextSong.stableKey}:${quality.apiValue}"

        prefetchJob = scope.launch {
            delay(3_000L)
            runCatching {
                val resolved = getCachedOrResolve(nextSong, quality, emptySet())
                cacheManager.prefetchHead(resolved.url, resolved.headers, cacheKey)
            }
        }
    }

    private suspend fun getCachedOrResolve(
        song: Song,
        quality: AudioQuality,
        skipLabels: Set<String>
    ): ResolvedAudioStream {
        val key = "${song.stableKey}:${quality.apiValue}"
        if (skipLabels.isEmpty()) {
            val hit = resolvedCache[key]
            if (hit != null && System.currentTimeMillis() - hit.savedAtMs < RESOLVED_CACHE_TTL_MS) {
                return hit.stream
            }
        }
        val fresh = pluginManager.resolveAudio(song, quality, skipLabels)
        resolvedCache[key] = CachedResolvedStream(fresh, System.currentTimeMillis())
        return fresh
    }

    fun switchToSource(sourceId: String, candidate: Song? = null) {
        val state = _uiState.value
        val song = candidate ?: state.currentSong ?: return
        val resumePos = if (candidate != null && candidate.title != state.currentSong?.title) 0L else _progressState.value.positionMs
        val gen = ++loadGeneration
        resolvedCache.remove("${song.stableKey}:${state.desiredQuality.apiValue}")
        _uiState.update { it.copy(status = PlaybackStatus.LOADING, errorMessage = "", isBuffering = true) }
        scope.launch {
            try {
                val resolved = pluginManager.resolveSpecificAudio(sourceId, song, state.desiredQuality)
                    ?: throw IllegalStateException("该音源暂无可用播放地址")
                if (gen != loadGeneration) return@launch
                startPreparedStream(song, resolved.url, resolved.headers, resolved.sourceLabel, resumePos, gen, isLocalFile = false)
            } catch (e: Exception) {
                if (gen == loadGeneration) {
                    _uiState.update { it.copy(status = PlaybackStatus.ERROR, isBuffering = false, errorMessage = e.message ?: "换源失败") }
                }
            }
        }
    }

    private fun retryNextSource() {
        loadCurrent(resetFailed = false, startPositionMs = _progressState.value.positionMs)
    }

    private fun loadCurrent(resetFailed: Boolean, startPositionMs: Long) {
        val song = _uiState.value.currentSong ?: return
        val gen = ++loadGeneration
        prefetchJob?.cancel()
        if (resetFailed) {
            failedLabels.clear()
            _uiState.update {
                it.copy(
                    status = PlaybackStatus.LOADING,
                    lyrics = emptyList(),
                    errorMessage = "",
                    activeSourceLabel = "",
                    durationMs = song.durationMs,
                    isBuffering = true
                )
            }
            _progressState.value = PlayerProgressState(startPositionMs, song.durationMs, System.currentTimeMillis())
            loadLyricsAsync(song, gen)
        } else {
            _uiState.update { it.copy(status = PlaybackStatus.LOADING, errorMessage = "正在切换备用音源...", isBuffering = true) }
        }

        // 切歌防爆音短暂淡出
        fadeJob?.cancel()
        exoPlayer?.let { p ->
            if (p.isPlaying && _uiState.value.fadeDurationMs > 0L) {
                fadeJob = scope.launch {
                    val steps = 4
                    val startVol = p.volume
                    for (i in 1..steps) {
                        if (gen != loadGeneration) return@launch
                        p.volume = startVol * (1f - i / steps.toFloat())
                        delay(25L)
                    }
                }
            }
        }

        scope.launch {
            try {
                // 优先零流量本地离线文件
                val localFile = resolveLocalDownload(song.stableKey)
                if (localFile != null && localFile.exists() && localFile.length() > 0L) {
                    if (gen != loadGeneration) return@launch
                    startPreparedStream(song, Uri.fromFile(localFile).toString(), emptyMap(), "本地离线", startPositionMs, gen, isLocalFile = true)
                    return@launch
                }

                val resolved = getCachedOrResolve(song, _uiState.value.desiredQuality, failedLabels)
                if (gen != loadGeneration) return@launch
                startPreparedStream(song, resolved.url, resolved.headers, resolved.sourceLabel, startPositionMs, gen, isLocalFile = false)
            } catch (e: Exception) {
                if (gen == loadGeneration) {
                    _uiState.update {
                        it.copy(
                            status = PlaybackStatus.ERROR,
                            isBuffering = false,
                            errorMessage = e.message ?: "未找到可用音源"
                        )
                    }
                }
            }
        }
    }

    private suspend fun startPreparedStream(
        song: Song,
        rawUrl: String,
        headers: Map<String, String>,
        sourceLabel: String,
        startPositionMs: Long,
        gen: Int,
        isLocalFile: Boolean
    ) {
        val uri = if (isLocalFile) {
            Uri.parse(rawUrl)
        } else {
            val (prepared, _) = cacheManager.prepareUri(rawUrl, headers)
            prepared
        }
        if (gen != loadGeneration) return
        val p = getOrCreateExoPlayer()
        ensureServiceStarted()
        val metadata = MediaMetadata.Builder()
            .setTitle(song.title)
            .setArtist(song.artistText)
            .setAlbumTitle(song.album?.name ?: "")
            .setArtworkUri(song.coverUrl?.let(Uri::parse))
            .build()
        val stableCacheKey = "${song.stableKey}:${_uiState.value.desiredQuality.apiValue}"
        val item = MediaItem.Builder()
            .setMediaId(song.stableKey)
            .setUri(uri)
            .setCustomCacheKey(stableCacheKey)
            .setMediaMetadata(metadata)
            .build()
        val source = ProgressiveMediaSource.Factory(cacheManager.buildDataSourceFactory(headers))
            .createMediaSource(item)
        p.setMediaSource(source, startPositionMs)
        p.setPlaybackSpeed(_uiState.value.playbackSpeed)

        // 柔和淡入起播
        fadeJob?.cancel()
        val fadeMs = _uiState.value.fadeDurationMs
        if (fadeMs > 0L) {
            p.volume = targetVolume * 0.15f
            fadeJob = scope.launch {
                val steps = 16
                val stepDelay = (fadeMs / steps).coerceAtLeast(30L)
                for (i in 1..steps) {
                    if (gen != loadGeneration) return@launch
                    val ratio = i / steps.toFloat()
                    p.volume = targetVolume * (0.15f + 0.85f * ratio)
                    delay(stepDelay)
                }
                p.volume = targetVolume
            }
        } else {
            p.volume = targetVolume
        }

        p.prepare()
        p.playWhenReady = true
        _uiState.update { it.copy(activeSourceLabel = sourceLabel, errorMessage = "") }
        onTrackStarted(song)
        startProgressTicker()
    }

    private fun loadLyricsAsync(song: Song, gen: Int) {
        scope.launch {
            try {
                val lyrics = pluginManager.fetchLyrics(song)
                if (gen == loadGeneration && lyrics != null) {
                    _uiState.update { it.copy(lyrics = lyrics.lines) }
                }
            } catch (_: Exception) {
            }
        }
    }

    fun release() {
        flushListenTime()
        progressJob?.cancel()
        prefetchJob?.cancel()
        fadeJob?.cancel()
        sleepJob?.cancel()
        exoPlayer?.release()
        exoPlayer = null
    }
}
