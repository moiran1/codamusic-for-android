package com.coda.android.core.player

import android.content.ComponentName
import android.content.Context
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
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.coda.android.core.model.AudioQuality
import com.coda.android.core.model.PersistedPlayerState
import com.coda.android.core.model.PlayMode
import com.coda.android.core.model.PlaybackStatus
import com.coda.android.core.model.Song
import com.coda.android.core.model.SourceSelectionMode
import com.coda.android.core.model.TimedLyricLine
import com.coda.android.core.plugins.PluginManager
import com.coda.android.core.plugins.ResolvedAudioStream
import com.google.common.util.concurrent.ListenableFuture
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
private const val MAX_CONSECUTIVE_FAILURES = 5
private const val PERSIST_TICK_INTERVAL_MS = 5_000L

data class PlayerUiState(
    val status: PlaybackStatus = PlaybackStatus.IDLE,
    val currentSong: Song? = null,
    val queue: List<Song> = emptyList(),
    val currentIndex: Int = -1,
    val playMode: PlayMode = PlayMode.SEQUENTIAL,
    val durationMs: Long = 0L,
    val desiredQuality: AudioQuality = AudioQuality.LOSSLESS,
    val sourceMode: SourceSelectionMode = SourceSelectionMode.AUTO,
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
    private val onTrackPlayedMs: (Song, Long) -> Unit,
    private val onPersistState: (PersistedPlayerState) -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private val _progressState = MutableStateFlow(PlayerProgressState())
    val progressState: StateFlow<PlayerProgressState> = _progressState.asStateFlow()

    private var exoPlayer: ExoPlayer? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var sessionBindAttempted = false
    private var progressJob: Job? = null
    private var prefetchJob: Job? = null
    private var fadeJob: Job? = null
    private var sleepJob: Job? = null

    private var loadGeneration = 0
    private val failedLabels = mutableSetOf<String>()
    private val resolvedCache = ConcurrentHashMap<String, CachedResolvedStream>()
    private var lastSeekAtMs = 0L
    private var lastPersistWallMs = 0L
    private var currentListenAccumMs = 0L
    private var lastListenTickWallMs = 0L
    private var targetVolume = 1f
    private var isAutoFetchingMore = false
    private var consecutiveFailures = 0

    var onNeedMoreAutoTracks: (suspend () -> List<Song>)? = null

    /**
     * 全局唯一 ExoPlayer 实例（供 PlaybackService ForwardingPlayer 复用）。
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
                                    persistNow()
                                } else {
                                    next(fromAuto = true)
                                }
                            }
                            Player.STATE_BUFFERING -> _uiState.update { it.copy(isBuffering = true, durationMs = dur) }
                            Player.STATE_READY -> {
                                consecutiveFailures = 0
                                _uiState.update {
                                    it.copy(
                                        isBuffering = false,
                                        durationMs = dur,
                                        status = if (playWhenReady) PlaybackStatus.PLAYING else PlaybackStatus.PAUSED
                                    )
                                }
                            }
                            else -> _uiState.update { it.copy(isBuffering = buffering) }
                        }
                        syncProgressNow()
                    }

                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        if (isPlaying) {
                            consecutiveFailures = 0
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
                            persistNow()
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
                            handleTrackTotalFailure(error.message ?: "播放失败")
                        }
                    }
                })
            }
        exoPlayer = p
        return p
    }

    /**
     * 安全绑定 Media3 MediaSessionService：绝不手动调用 startForegroundService，
     * 彻底根治 Android 12+/卓易通 ForegroundServiceDidNotStartInTimeException 闪退。
     */
    private fun ensureMediaSessionBound() {
        if (sessionBindAttempted) return
        sessionBindAttempted = true
        runCatching {
            val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            val future = MediaController.Builder(context, token).buildAsync()
            future.addListener({
                runCatching { future.get() }
            }, ContextCompat.getMainExecutor(context))
            controllerFuture = future
        }.onFailure { e ->
            sessionBindAttempted = false
            pluginManager.log("player", "warn", "绑定媒体会话失败：${e.message}")
        }
    }

    fun restorePersistedState(state: PersistedPlayerState) {
        if (state.queue.isEmpty()) {
            targetVolume = state.volume.coerceIn(0f, 1f)
            _uiState.update {
                it.copy(
                    playMode = state.playMode,
                    playbackSpeed = state.playbackSpeed.coerceIn(0.5f, 2f),
                    volume = targetVolume,
                    desiredQuality = state.desiredQuality,
                    sourceMode = state.sourceMode
                )
            }
            return
        }
        val idx = state.currentIndex.coerceIn(0, state.queue.lastIndex)
        val song = state.queue[idx]
        targetVolume = state.volume.coerceIn(0f, 1f)
        _uiState.update {
            it.copy(
                status = PlaybackStatus.PAUSED,
                queue = state.queue,
                currentIndex = idx,
                currentSong = song,
                durationMs = song.durationMs,
                playMode = state.playMode,
                playbackSpeed = state.playbackSpeed.coerceIn(0.5f, 2f),
                volume = targetVolume,
                desiredQuality = state.desiredQuality,
                sourceMode = state.sourceMode
            )
        }
        _progressState.value = PlayerProgressState(
            positionMs = state.positionMs.coerceAtLeast(0L),
            durationMs = song.durationMs,
            wallClockMs = System.currentTimeMillis()
        )
        loadLyricsAsync(song, loadGeneration)
    }

    fun persistNow() {
        val st = _uiState.value
        onPersistState(
            PersistedPlayerState(
                queue = st.queue.take(300),
                currentIndex = st.currentIndex,
                positionMs = _progressState.value.positionMs.coerceAtLeast(0L),
                playMode = st.playMode,
                playbackSpeed = st.playbackSpeed,
                volume = targetVolume,
                desiredQuality = st.desiredQuality,
                sourceMode = st.sourceMode
            )
        )
        lastPersistWallMs = System.currentTimeMillis()
    }

    private fun startProgressTicker() {
        if (progressJob?.isActive == true) return
        progressJob = scope.launch {
            while (true) {
                syncProgressNow()
                val now = System.currentTimeMillis()
                if (exoPlayer?.isPlaying == true && now - lastPersistWallMs >= PERSIST_TICK_INTERVAL_MS) {
                    persistNow()
                }
                delay(250L)
            }
        }
    }

    private fun syncProgressNow() {
        val p = exoPlayer ?: return
        if (_uiState.value.status == PlaybackStatus.LOADING) return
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

    private fun handleTrackTotalFailure(message: String) {
        consecutiveFailures += 1
        if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
            pluginManager.log("player", "error", "连续失败 $consecutiveFailures 首，已触发保护暂停")
            _uiState.update {
                it.copy(
                    status = PlaybackStatus.ERROR,
                    isBuffering = false,
                    errorMessage = "连续 $consecutiveFailures 首播放失败，已自动暂停（请检查网络或音源）"
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                status = PlaybackStatus.ERROR,
                isBuffering = false,
                errorMessage = message
            )
        }
    }

    fun setQuality(quality: AudioQuality) {
        _uiState.update { it.copy(desiredQuality = quality) }
        persistNow()
    }

    fun setQualityAndReload(quality: AudioQuality) {
        val old = _uiState.value.desiredQuality
        _uiState.update { it.copy(desiredQuality = quality) }
        persistNow()
        val song = _uiState.value.currentSong ?: return
        if (old != quality && (_uiState.value.status == PlaybackStatus.PLAYING || _uiState.value.status == PlaybackStatus.PAUSED)) {
            resolvedCache.remove("${song.stableKey}:${quality.apiValue}")
            loadCurrent(resetFailed = true, startPositionMs = _progressState.value.positionMs)
        }
    }

    fun setSourceMode(mode: SourceSelectionMode) {
        _uiState.update { it.copy(sourceMode = mode) }
        resolvedCache.clear()
        persistNow()
    }

    fun setFadeDurationMs(ms: Long) {
        _uiState.update { it.copy(fadeDurationMs = ms.coerceIn(0L, 6000L)) }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        exoPlayer?.setPlaybackSpeed(clamped)
        _uiState.update { it.copy(playbackSpeed = clamped) }
        persistNow()
    }

    fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        targetVolume = clamped
        exoPlayer?.volume = clamped
        _uiState.update { it.copy(volume = clamped) }
        persistNow()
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
        persistNow()
    }

    fun appendToQueue(song: Song) {
        val q = _uiState.value.queue
        if (q.none { it.stableKey == song.stableKey }) {
            _uiState.update { it.copy(queue = q + song) }
            persistNow()
        }
    }

    fun playNext(song: Song) {
        val st = _uiState.value
        if (st.queue.isEmpty() || st.currentIndex < 0) {
            playQueue(listOf(song), 0)
            return
        }
        val existingIdx = st.queue.indexOfFirst { it.stableKey == song.stableKey }
        val mutable = st.queue.toMutableList()
        var cur = st.currentIndex
        if (existingIdx == cur) return
        if (existingIdx >= 0) {
            mutable.removeAt(existingIdx)
            if (existingIdx < cur) cur -= 1
        }
        val insertIdx = (cur + 1).coerceIn(0, mutable.size)
        mutable.add(insertIdx, song)
        _uiState.update { it.copy(queue = mutable, currentIndex = cur) }
        persistNow()
    }

    fun clearQueue() {
        flushListenTime()
        prefetchJob?.cancel()
        cacheManager.cancelActivePrefetch()
        exoPlayer?.stop()
        exoPlayer?.clearMediaItems()
        _uiState.update {
            it.copy(
                status = PlaybackStatus.IDLE,
                currentSong = null,
                queue = emptyList(),
                currentIndex = -1,
                durationMs = 0L,
                lyrics = emptyList(),
                activeSourceLabel = "",
                isBuffering = false,
                errorMessage = ""
            )
        }
        _progressState.value = PlayerProgressState(0L, 0L, System.currentTimeMillis())
        persistNow()
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val q = _uiState.value.queue.toMutableList()
        if (fromIndex !in q.indices || toIndex !in q.indices || fromIndex == toIndex) return
        val item = q.removeAt(fromIndex)
        q.add(toIndex, item)
        val cur = _uiState.value.currentIndex
        val newCur = when {
            cur == fromIndex -> toIndex
            fromIndex < cur && toIndex >= cur -> cur - 1
            fromIndex > cur && toIndex <= cur -> cur + 1
            else -> cur
        }
        _uiState.update { it.copy(queue = q, currentIndex = newCur, currentSong = q.getOrNull(newCur)) }
        persistNow()
    }

    fun retryLoadLyrics() {
        val song = _uiState.value.currentSong ?: return
        loadLyricsAsync(song, loadGeneration)
    }

    fun playQueue(songs: List<Song>, startIndex: Int, autoRoamProvider: (suspend () -> List<Song>)? = null) {
        if (songs.isEmpty()) return
        onNeedMoreAutoTracks = autoRoamProvider
        consecutiveFailures = 0
        flushListenTime()
        val idx = startIndex.coerceIn(0, songs.lastIndex)
        _uiState.update {
            it.copy(
                queue = songs,
                currentIndex = idx,
                currentSong = songs[idx]
            )
        }
        persistNow()
        loadCurrent(resetFailed = true, startPositionMs = 0L)
    }

    fun playAt(index: Int) {
        val q = _uiState.value.queue
        if (index !in q.indices) return
        consecutiveFailures = 0
        flushListenTime()
        _uiState.update { it.copy(currentIndex = index, currentSong = q[index]) }
        persistNow()
        loadCurrent(resetFailed = true, startPositionMs = 0L)
    }

    fun removeFromQueue(index: Int) {
        val q = _uiState.value.queue.toMutableList()
        if (index !in q.indices) return
        val cur = _uiState.value.currentIndex
        val wasCurrent = index == cur
        q.removeAt(index)
        if (q.isEmpty()) {
            flushListenTime()
            prefetchJob?.cancel()
            cacheManager.cancelActivePrefetch()
            exoPlayer?.stop()
            exoPlayer?.clearMediaItems()
            _uiState.update {
                it.copy(
                    status = PlaybackStatus.IDLE,
                    currentSong = null,
                    queue = emptyList(),
                    currentIndex = -1,
                    durationMs = 0L,
                    lyrics = emptyList(),
                    activeSourceLabel = "",
                    isBuffering = false,
                    errorMessage = ""
                )
            }
            _progressState.value = PlayerProgressState(0L, 0L, System.currentTimeMillis())
            persistNow()
            return
        }
        val nextIdx = when {
            index < cur -> cur - 1
            wasCurrent -> cur.coerceAtMost(q.lastIndex)
            else -> cur
        }
        _uiState.update { it.copy(queue = q, currentIndex = nextIdx, currentSong = q.getOrNull(nextIdx)) }
        persistNow()
        if (wasCurrent) {
            loadCurrent(resetFailed = true, startPositionMs = 0L)
        }
    }

    fun togglePlayPause() {
        val p = exoPlayer ?: getOrCreateExoPlayer()
        if (p.isPlaying) {
            p.pause()
        } else if (_uiState.value.currentSong != null && (_uiState.value.status == PlaybackStatus.ERROR || p.playbackState == Player.STATE_IDLE)) {
            consecutiveFailures = 0
            loadCurrent(resetFailed = true, startPositionMs = _progressState.value.positionMs)
        } else {
            ensureMediaSessionBound()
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
        persistNow()
    }

    fun next(fromAuto: Boolean = false) {
        val state = _uiState.value
        if (state.queue.isEmpty()) return
        if (!fromAuto) {
            consecutiveFailures = 0
            flushListenTime()
        }
        val nextIdx = computeNextIndex(state, fromAuto)
        if (nextIdx < 0) return
        _uiState.update { it.copy(currentIndex = nextIdx, currentSong = state.queue[nextIdx]) }
        persistNow()
        loadCurrent(resetFailed = true, startPositionMs = 0L)
        maybeFetchMoreAutoTracks(nextIdx)
    }

    fun previous() {
        val state = _uiState.value
        if (state.queue.isEmpty()) return
        consecutiveFailures = 0
        flushListenTime()
        if (_progressState.value.positionMs > 4_000L) {
            seekTo(0L)
            return
        }
        val prevIdx = if (state.currentIndex <= 0) state.queue.lastIndex else state.currentIndex - 1
        _uiState.update { it.copy(currentIndex = prevIdx, currentSong = state.queue[prevIdx]) }
        persistNow()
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
                    persistNow()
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
        val sourceMode = state.sourceMode
        val cacheKey = "${nextSong.stableKey}:${quality.apiValue}"

        prefetchJob = scope.launch {
            delay(3_000L)
            // 并行预热下一首音频首段 + 下一首歌词（切下一首瞬间 0ms 秒出歌词）
            launch {
                runCatching {
                    val resolved = getCachedOrResolve(nextSong, quality, emptySet(), sourceMode)
                    cacheManager.prefetchHead(resolved.url, resolved.headers, cacheKey)
                }
            }
            launch {
                runCatching { pluginManager.fetchLyrics(nextSong) }
            }
        }
    }

    private suspend fun getCachedOrResolve(
        song: Song,
        quality: AudioQuality,
        skipLabels: Set<String>,
        sourceMode: SourceSelectionMode
    ): ResolvedAudioStream {
        val key = "${song.stableKey}:${quality.apiValue}:${sourceMode.apiValue}"
        if (skipLabels.isEmpty()) {
            val hit = resolvedCache[key]
            if (hit != null && System.currentTimeMillis() - hit.savedAtMs < RESOLVED_CACHE_TTL_MS) {
                return hit.stream
            }
        }
        val fresh = pluginManager.resolveAudio(song, quality, skipLabels, sourceMode)
        if (!fresh.isTrial) {
            resolvedCache[key] = CachedResolvedStream(fresh, System.currentTimeMillis())
        }
        return fresh
    }

    /**
     * 原子切源：先解析目标候选音源，只有拿到可用地址后才替换当前播放；
     * 若失败则完全不影响原歌曲继续播放，并将失败原因返回给弹窗就地标红展示。
     */
    suspend fun trySwitchCandidate(sourceId: String, candidate: Song? = null): Result<Unit> {
        val state = _uiState.value
        val current = state.currentSong ?: return Result.failure(IllegalStateException("当前未在播放"))
        val targetSong = candidate ?: current
        return try {
            val resolved = pluginManager.resolveSpecificAudio(sourceId, targetSong, state.desiredQuality)
                ?: throw IllegalStateException("该音源暂无可用播放地址")
            val preserve = shouldPreservePositionOnSwitch(current, targetSong)
            val resumePos = if (preserve) _progressState.value.positionMs else 0L
            val gen = ++loadGeneration
            resolvedCache.remove("${targetSong.stableKey}:${state.desiredQuality.apiValue}:${state.sourceMode.apiValue}")
            if (targetSong.stableKey != current.stableKey) {
                val q = state.queue.toMutableList()
                if (state.currentIndex in q.indices) q[state.currentIndex] = targetSong
                _uiState.update { it.copy(currentSong = targetSong, queue = q, durationMs = targetSong.durationMs.takeIf { d -> d > 0L } ?: it.durationMs) }
                loadLyricsAsync(targetSong, gen)
            }
            startPreparedStream(targetSong, resolved.url, resolved.headers, resolved.sourceLabel, resumePos, gen, isLocalFile = false)
            persistNow()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun retryNextSource() {
        loadCurrent(resetFailed = false, startPositionMs = _progressState.value.positionMs)
    }

    private fun loadCurrent(resetFailed: Boolean, startPositionMs: Long) {
        val song = _uiState.value.currentSong ?: return
        val gen = ++loadGeneration
        prefetchJob?.cancel()
        cacheManager.cancelActivePrefetch()
        if (resetFailed) {
            failedLabels.clear()
            // 切歌瞬间立即停掉旧曲播放，阻断进度条残留上一首位置
            exoPlayer?.pause()
            exoPlayer?.stop()
            val cachedLyrics = pluginManager.getCachedLyrics(song)
            _uiState.update {
                it.copy(
                    status = PlaybackStatus.LOADING,
                    lyrics = cachedLyrics?.lines.orEmpty(),
                    errorMessage = "",
                    activeSourceLabel = "",
                    durationMs = song.durationMs,
                    isBuffering = true
                )
            }
            _progressState.value = PlayerProgressState(startPositionMs, song.durationMs, System.currentTimeMillis())
            if (cachedLyrics == null) {
                loadLyricsAsync(song, gen)
            }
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

                val st = _uiState.value
                val resolved = getCachedOrResolve(song, st.desiredQuality, failedLabels, st.sourceMode)
                if (gen != loadGeneration) return@launch
                startPreparedStream(song, resolved.url, resolved.headers, resolved.sourceLabel, startPositionMs, gen, isLocalFile = false)
            } catch (e: Exception) {
                if (gen == loadGeneration) {
                    handleTrackTotalFailure(e.message ?: "未找到可用音源")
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
        ensureMediaSessionBound()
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
                val lyrics = pluginManager.fetchLyrics(song) ?: return@launch
                if (gen == loadGeneration) {
                    _uiState.update { it.copy(lyrics = lyrics.lines) }
                }
                // 外文歌词缺译文时后台静默补译文并热更新，绝不阻塞主歌词首显
                val upgraded = pluginManager.fetchTranslationUpgradeIfForeign(song, lyrics)
                if (upgraded != null && gen == loadGeneration) {
                    _uiState.update { it.copy(lyrics = upgraded.lines) }
                }
            } catch (_: Exception) {
            }
        }
    }

    fun release() {
        persistNow()
        flushListenTime()
        progressJob?.cancel()
        prefetchJob?.cancel()
        cacheManager.cancelActivePrefetch()
        fadeJob?.cancel()
        sleepJob?.cancel()
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        exoPlayer?.release()
        exoPlayer = null
    }
}
