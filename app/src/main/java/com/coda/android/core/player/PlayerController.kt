package com.coda.android.core.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.coda.android.core.model.AudioQuality
import com.coda.android.core.model.PlayMode
import com.coda.android.core.model.PlaybackStatus
import com.coda.android.core.model.Song
import com.coda.android.core.model.TimedLyricLine
import com.coda.android.core.plugins.PluginManager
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
import kotlin.random.Random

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
    val playbackSpeed: Float = 1f
)

data class PlayerProgressState(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val wallClockMs: Long = System.currentTimeMillis()
)

@OptIn(UnstableApi::class)
class PlayerController(
    private val context: Context,
    private val pluginManager: PluginManager,
    private val cacheManager: AudioCacheManager,
    private val onTrackStarted: (Song) -> Unit,
    private val onTrackPlayedMs: (Song, Long) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private val _progressState = MutableStateFlow(PlayerProgressState())
    val progressState: StateFlow<PlayerProgressState> = _progressState.asStateFlow()

    private var exoPlayer: ExoPlayer? = null
    private var mediaController: MediaController? = null
    private var progressJob: Job? = null
    private var loadGeneration = 0
    private val failedLabels = mutableSetOf<String>()
    private var lastSeekAtMs = 0L
    private var currentListenAccumMs = 0L
    private var lastListenTickWallMs = 0L

    init {
        connectService()
    }

    private fun connectService() {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            try {
                mediaController = future.get()
            } catch (_: Exception) {
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun ensurePlayer(): ExoPlayer {
        exoPlayer?.let { return it }
        val p = ExoPlayer.Builder(context)
            .build()
            .apply {
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        val buffering = playbackState == Player.STATE_BUFFERING
                        val dur = duration.takeIf { it > 0 } ?: _uiState.value.durationMs
                        when (playbackState) {
                            Player.STATE_ENDED -> {
                                flushListenTime()
                                next(fromAuto = true)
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
                        if (label.isNotEmpty() && label !in failedLabels) {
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

    fun adjustLyricOffset(deltaMs: Long) {
        _uiState.update { it.copy(lyricOffsetMs = (it.lyricOffsetMs + deltaMs).coerceIn(-10_000L, 10_000L)) }
    }

    fun cyclePlayMode() {
        _uiState.update { it.copy(playMode = it.playMode.next()) }
    }

    fun playQueue(songs: List<Song>, startIndex: Int) {
        if (songs.isEmpty()) return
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
        val p = exoPlayer ?: return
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
        if (now - lastSeekAtMs < 120L) return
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
        val nextIdx = when {
            fromAuto && state.playMode == PlayMode.SINGLE -> state.currentIndex
            state.playMode == PlayMode.SHUFFLE && state.queue.size > 1 -> {
                var r = Random.nextInt(state.queue.size)
                if (r == state.currentIndex) r = (r + 1) % state.queue.size
                r
            }
            else -> (state.currentIndex + 1) % state.queue.size
        }
        _uiState.update { it.copy(currentIndex = nextIdx, currentSong = state.queue[nextIdx]) }
        loadCurrent(resetFailed = true, startPositionMs = 0L)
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

    fun switchToSource(sourceId: String, candidate: Song? = null) {
        val state = _uiState.value
        val song = candidate ?: state.currentSong ?: return
        val resumePos = if (candidate != null && candidate.title != state.currentSong?.title) 0L else _progressState.value.positionMs
        val gen = ++loadGeneration
        _uiState.update { it.copy(status = PlaybackStatus.LOADING, errorMessage = "", isBuffering = true) }
        scope.launch {
            try {
                val resolved = pluginManager.resolveSpecificAudio(sourceId, song, state.desiredQuality)
                    ?: throw IllegalStateException("该音源暂无可用播放地址")
                if (gen != loadGeneration) return@launch
                startPreparedStream(song, resolved.url, resolved.headers, resolved.sourceLabel, resumePos, gen)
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

        scope.launch {
            try {
                val resolved = pluginManager.resolveAudio(song, _uiState.value.desiredQuality, failedLabels)
                if (gen != loadGeneration) return@launch
                startPreparedStream(song, resolved.url, resolved.headers, resolved.sourceLabel, startPositionMs, gen)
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
        gen: Int
    ) {
        val (uri, _) = cacheManager.prepareUri(rawUrl, headers)
        if (gen != loadGeneration) return
        val p = ensurePlayer()
        val metadata = MediaMetadata.Builder()
            .setTitle(song.title)
            .setArtist(song.artistText)
            .setAlbumTitle(song.album?.name ?: "")
            .setArtworkUri(song.coverUrl?.let(Uri::parse))
            .build()
        val item = MediaItem.Builder()
            .setMediaId(song.stableKey)
            .setUri(uri)
            .setMediaMetadata(metadata)
            .build()
        val source = ProgressiveMediaSource.Factory(cacheManager.buildDataSourceFactory(headers))
            .createMediaSource(item)
        p.setMediaSource(source, startPositionMs)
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
        exoPlayer?.release()
        exoPlayer = null
        mediaController?.release()
        mediaController = null
    }
}
