package com.coda.android

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import com.coda.android.core.plugins.IncomingImportKind
import com.coda.android.core.plugins.classifyIncomingImport
import com.coda.android.core.plugins.extractUrlsFromMultilineText
import kotlinx.coroutines.withContext
import com.coda.android.core.model.AppThemeId
import com.coda.android.core.model.AudioQuality
import com.coda.android.core.model.LocalPlaylist
import com.coda.android.core.model.NavLayoutMode
import com.coda.android.core.model.NavTabId
import com.coda.android.core.model.PlayHistoryEntry
import com.coda.android.core.model.PlayStatEntry
import com.coda.android.core.model.Song
import com.coda.android.core.model.WebSessionRequest
import com.coda.android.core.net.OkHttpNetProvider
import com.coda.android.core.player.AudioCacheManager
import com.coda.android.core.player.PlayerController
import com.coda.android.core.plugins.PluginManager
import com.coda.android.core.sandbox.WebViewSandboxHost
import com.coda.android.core.storage.AppPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

class CodaApplication : Application() {
    lateinit var runtime: AppRuntime
        private set

    override fun onCreate() {
        super.onCreate()
        runtime = AppRuntime(this)
    }
}

class AppRuntime(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val prefs = AppPreferences(appContext)
    val netProvider = OkHttpNetProvider()
    val sandboxHost = WebViewSandboxHost(appContext)
    val cacheManager = AudioCacheManager(appContext, netProvider).apply {
        setMaxLimitMb(prefs.cacheLimitMb)
    }

    private val _toastText = MutableStateFlow("")
    val toastText: StateFlow<String> = _toastText.asStateFlow()

    private val _webSession = MutableStateFlow<WebSessionRequest?>(null)
    val webSession: StateFlow<WebSessionRequest?> = _webSession.asStateFlow()

    private val _themeId = MutableStateFlow(prefs.themeId)
    val themeId: StateFlow<AppThemeId> = _themeId.asStateFlow()

    private val _navLayoutMode = MutableStateFlow(prefs.navLayoutMode)
    val navLayoutMode: StateFlow<NavLayoutMode> = _navLayoutMode.asStateFlow()

    private val _navTabOrder = MutableStateFlow(prefs.navTabOrder)
    val navTabOrder: StateFlow<List<NavTabId>> = _navTabOrder.asStateFlow()

    private val _transitionAnimEnabled = MutableStateFlow(prefs.transitionAnimEnabled)
    val transitionAnimEnabled: StateFlow<Boolean> = _transitionAnimEnabled.asStateFlow()

    private val _vinylModeEnabled = MutableStateFlow(prefs.vinylModeEnabled)
    val vinylModeEnabled: StateFlow<Boolean> = _vinylModeEnabled.asStateFlow()

    private val _likedSongs = MutableStateFlow(prefs.likedSongs)
    val likedSongs: StateFlow<List<Song>> = _likedSongs.asStateFlow()

    private val _dislikedKeys = MutableStateFlow(prefs.dislikedKeys)
    val dislikedKeys: StateFlow<Set<String>> = _dislikedKeys.asStateFlow()

    private val _localPlaylists = MutableStateFlow(prefs.localPlaylists)
    val localPlaylists: StateFlow<List<LocalPlaylist>> = _localPlaylists.asStateFlow()

    private val _playHistory = MutableStateFlow(prefs.playHistory)
    val playHistory: StateFlow<List<PlayHistoryEntry>> = _playHistory.asStateFlow()

    private val _playStats = MutableStateFlow(prefs.playStats)
    val playStats: StateFlow<List<PlayStatEntry>> = _playStats.asStateFlow()

    private val _pluginSources = MutableStateFlow(prefs.pluginSources)
    val pluginSources: StateFlow<List<String>> = _pluginSources.asStateFlow()

    private val _pickerSong = MutableStateFlow<Song?>(null)
    val pickerSong: StateFlow<Song?> = _pickerSong.asStateFlow()

    val pluginManager = PluginManager(
        context = appContext,
        prefs = prefs,
        sandboxHost = sandboxHost,
        netProvider = netProvider,
        onToast = { showToast(it) },
        onOpenWebSession = { req ->
            scope.launch { _webSession.value = req }
        }
    )

    val player = PlayerController(
        context = appContext,
        pluginManager = pluginManager,
        cacheManager = cacheManager,
        onTrackStarted = { song -> recordTrackStarted(song) },
        onTrackPlayedMs = { song, ms -> recordListenMs(song, ms) }
    ).apply {
        setQuality(prefs.desiredQuality)
    }

    init {
        sandboxHost.setOnCrashCallback {
            pluginManager.log("sandbox", "warn", "WebView 沙箱崩溃，正在自动重建恢复...")
            scope.launch { pluginManager.restoreAllAsync() }
        }
    }

    fun startRestore() {
        scope.launch { pluginManager.restoreAllAsync() }
    }

    fun showToast(message: String) {
        scope.launch {
            Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
            _toastText.value = message
        }
    }

    fun dismissWebSession() {
        _webSession.value = null
    }

    fun openPlaylistPicker(song: Song) {
        _pickerSong.value = song
    }

    fun closePlaylistPicker() {
        _pickerSong.value = null
    }

    fun setTheme(id: AppThemeId) {
        prefs.themeId = id
        _themeId.value = id
    }

    fun setNavLayoutMode(mode: NavLayoutMode) {
        prefs.navLayoutMode = mode
        _navLayoutMode.value = mode
    }

    fun setTransitionAnimEnabled(enabled: Boolean) {
        prefs.transitionAnimEnabled = enabled
        _transitionAnimEnabled.value = enabled
    }

    fun setVinylModeEnabled(enabled: Boolean) {
        prefs.vinylModeEnabled = enabled
        _vinylModeEnabled.value = enabled
    }

    fun setDesiredQuality(q: AudioQuality) {
        prefs.desiredQuality = q
        player.setQuality(q)
    }

    fun setCacheLimitMb(mb: Int) {
        prefs.cacheLimitMb = mb
        cacheManager.setMaxLimitMb(mb)
    }

    fun addPluginSource(url: String) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return
        val next = listOf(trimmed) + _pluginSources.value.filterNot { it == trimmed }
        prefs.pluginSources = next
        _pluginSources.value = next
    }

    fun removePluginSource(url: String) {
        val next = _pluginSources.value.filterNot { it == url }
        prefs.pluginSources = next
        _pluginSources.value = next
    }

    fun importFromUri(uri: Uri) {
        scope.launch {
            runCatching {
                val (fileName, bytes) = withContext(Dispatchers.IO) {
                    val name = queryDisplayName(uri)
                    val data = appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("无法打开所选文件")
                    Pair(name, data)
                }
                when (classifyIncomingImport(fileName, bytes)) {
                    IncomingImportKind.CODA_PLUGIN -> {
                        val rec = pluginManager.installPluginFromBytes(bytes, sourceUrl = uri.toString())
                        showToast("已安装插件：${rec.manifest.name}")
                    }
                    IncomingImportKind.LX_SCRIPT -> {
                        val fallback = fileName?.substringBeforeLast('.')?.ifBlank { "洛雪音源" } ?: "洛雪音源"
                        val rec = pluginManager.installLxScript(
                            code = String(bytes, Charsets.UTF_8),
                            fallbackName = fallback,
                            sourceUrl = uri.toString()
                        )
                        showToast("已导入洛雪音源：${rec.name}")
                    }
                }
            }.onFailure { e ->
                pluginManager.log("import", "error", "外部文件导入失败 ($uri)：${e.javaClass.simpleName}: ${e.message}")
                showToast("导入失败：${e.message}")
            }
        }
    }

    fun importFromSharedText(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty()) return
        scope.launch {
            val urls = extractUrlsFromMultilineText(text)
            if (urls.isNotEmpty()) {
                var ok = 0
                var fail = 0
                for (u in urls) {
                    val res = runCatching {
                        val path = u.substringBefore('?').substringBefore('#').lowercase()
                        if (path.endsWith(".codaplugin") || path.endsWith(".zip")) {
                            pluginManager.installPluginFromUrl(u)
                        } else {
                            pluginManager.installLxScriptFromUrl(u)
                        }
                    }
                    if (res.isSuccess) ok++ else {
                        fail++
                        pluginManager.log("import", "error", "分享链接导入失败 ($u)：${res.exceptionOrNull()?.message}")
                    }
                }
                showToast(if (fail == 0) "已从链接导入 $ok 项" else "导入完成：成功 $ok，失败 $fail")
                return@launch
            }
            val looksLikeJs = text.length > 40 && (
                text.contains("lx") || text.contains("EVENT_NAMES") ||
                    text.contains("@name") || text.contains("function")
                )
            if (looksLikeJs) {
                runCatching {
                    val rec = pluginManager.installLxScript(text)
                    showToast("已导入洛雪音源：${rec.name}")
                }.onFailure { e ->
                    pluginManager.log("import", "error", "分享脚本导入失败：${e.message}")
                    showToast("导入失败：${e.message}")
                }
            }
        }
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    fun moveTab(index: Int, delta: Int) {
        val list = _navTabOrder.value.toMutableList()
        val target = index + delta
        if (index !in list.indices || target !in list.indices) return
        val tmp = list[index]
        list[index] = list[target]
        list[target] = tmp
        prefs.navTabOrder = list
        _navTabOrder.value = list
    }

    fun isLiked(song: Song): Boolean = _likedSongs.value.any { it.stableKey == song.stableKey }

    fun toggleLike(song: Song) {
        val list = _likedSongs.value.toMutableList()
        val idx = list.indexOfFirst { it.stableKey == song.stableKey }
        if (idx >= 0) {
            list.removeAt(idx)
            showToast("已取消喜欢")
        } else {
            list.add(0, song)
            showToast("已加入我喜欢的音乐")
        }
        prefs.likedSongs = list
        _likedSongs.value = list
    }

    fun toggleDislike(song: Song) {
        val next = _dislikedKeys.value.toMutableSet()
        if (song.stableKey in next) {
            next.remove(song.stableKey)
            showToast("已移出不感兴趣")
        } else {
            next.add(song.stableKey)
            showToast("已标记不感兴趣")
        }
        prefs.dislikedKeys = next
        _dislikedKeys.value = next
    }

    fun createLocalPlaylist(title: String): LocalPlaylist {
        val pl = LocalPlaylist(
            id = "local_${UUID.randomUUID().toString().take(8)}",
            title = title.trim(),
            createdAt = System.currentTimeMillis()
        )
        val next = listOf(pl) + _localPlaylists.value
        prefs.localPlaylists = next
        _localPlaylists.value = next
        return pl
    }

    fun addSongToPlaylist(playlistId: String, song: Song) {
        val next = _localPlaylists.value.map { pl ->
            if (pl.id == playlistId && pl.songs.none { it.stableKey == song.stableKey }) {
                pl.copy(songs = listOf(song) + pl.songs)
            } else pl
        }
        prefs.localPlaylists = next
        _localPlaylists.value = next
        showToast("已添加到歌单")
    }

    fun deleteLocalPlaylist(playlistId: String) {
        val next = _localPlaylists.value.filterNot { it.id == playlistId }
        prefs.localPlaylists = next
        _localPlaylists.value = next
    }

    fun clearHistory() {
        prefs.playHistory = emptyList()
        _playHistory.value = emptyList()
    }

    fun clearStats() {
        prefs.playStats = emptyList()
        _playStats.value = emptyList()
    }

    private fun recordTrackStarted(song: Song) {
        val hist = (listOf(PlayHistoryEntry(song, System.currentTimeMillis())) +
            _playHistory.value.filterNot { it.song.stableKey == song.stableKey }).take(200)
        prefs.playHistory = hist
        _playHistory.value = hist

        val stats = _playStats.value.toMutableList()
        val idx = stats.indexOfFirst { it.key == song.stableKey }
        if (idx >= 0) {
            val old = stats[idx]
            stats[idx] = old.copy(playCount = old.playCount + 1, coverUrl = song.coverUrl ?: old.coverUrl)
        } else {
            stats.add(PlayStatEntry(song.stableKey, song.title, song.artistText, song.provider, song.coverUrl, 1, 0L))
        }
        prefs.playStats = stats
        _playStats.value = stats
    }

    private fun recordListenMs(song: Song, ms: Long) {
        val stats = _playStats.value.toMutableList()
        val idx = stats.indexOfFirst { it.key == song.stableKey }
        if (idx >= 0) {
            stats[idx] = stats[idx].copy(listenMs = stats[idx].listenMs + ms)
            prefs.playStats = stats
            _playStats.value = stats
        }
    }
}
