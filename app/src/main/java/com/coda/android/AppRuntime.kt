package com.coda.android

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import com.coda.android.core.app.ShareLinkParser
import com.coda.android.core.app.ShareResourceKind
import com.coda.android.core.app.songSignature
import com.coda.android.core.crypto.HostCrypto
import com.coda.android.core.decryption.AudioContainer
import com.coda.android.core.decryption.ContentDecryption
import com.coda.android.core.model.AccountRecord
import com.coda.android.core.model.Album
import com.coda.android.core.model.AppThemeId
import com.coda.android.core.model.Artist
import com.coda.android.core.model.AudioQuality
import com.coda.android.core.model.BackupPayload
import com.coda.android.core.model.DailyListenRecord
import com.coda.android.core.model.DislikedSongEntry
import com.coda.android.core.model.DownloadedTrackRecord
import com.coda.android.core.model.LocalPlaylist
import com.coda.android.core.model.NavLayoutMode
import com.coda.android.core.model.NavTabId
import com.coda.android.core.model.PlayHistoryEntry
import com.coda.android.core.model.PlayStatEntry
import com.coda.android.core.model.Playlist
import com.coda.android.core.model.Song
import com.coda.android.core.model.SourceSelectionMode
import com.coda.android.core.model.TastePreferenceConfig
import com.coda.android.core.model.WebSessionRequest
import com.coda.android.core.net.NetRequest
import com.coda.android.core.net.OkHttpNetProvider
import com.coda.android.core.player.AudioCacheManager
import com.coda.android.core.player.PlayerController
import com.coda.android.core.plugins.IncomingImportKind
import com.coda.android.core.plugins.PluginManager
import com.coda.android.core.plugins.classifyIncomingImport
import com.coda.android.core.plugins.extractUrlsFromMultilineText
import com.coda.android.core.sandbox.WebViewSandboxHost
import com.coda.android.core.storage.AppPreferences
import com.coda.android.core.storage.CrashReporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

class CodaApplication : Application() {
    lateinit var runtime: AppRuntime
        private set

    override fun onCreate() {
        super.onCreate()
        CrashReporter.install(this)
        runtime = AppRuntime(this)
    }
}

data class CachedHomePartition(
    val playlists: List<Playlist> = emptyList(),
    val charts: List<Playlist> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val songs: List<Song> = emptyList(),
    val categories: List<String> = emptyList(),
    val selectedCategory: String = "",
    val categoryPlaylists: List<Playlist> = emptyList(),
    val pluginVersion: Int = -1
)

data class CachedForYouSong(val song: Song, val reason: String)
data class CachedForYouPlaylist(val playlist: Playlist, val reason: String)
data class CachedForYouState(
    val songs: List<CachedForYouSong> = emptyList(),
    val playlists: List<CachedForYouPlaylist> = emptyList(),
    val loadedKey: String = ""
)

data class CachedLibraryPlatformData(
    val playlists: List<Playlist> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val cloudSongs: List<Song> = emptyList(),
    val loadedKey: String = ""
)

class AppRuntime(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val prefs = AppPreferences(appContext)
    val netProvider = OkHttpNetProvider()
    val sandboxHost = WebViewSandboxHost(appContext)
    val cacheManager = AudioCacheManager(appContext, netProvider, initialLimitMb = prefs.cacheLimitMb)

    // 内存级一级页缓存：切换导航菜单零刷新、秒回原列表与滚动位置
    val homeFeedCache = mutableMapOf<String, CachedHomePartition>()
    var forYouCache = CachedForYouState()
    var libraryCache = CachedLibraryPlatformData()

    private val _toastText = MutableStateFlow("")
    val toastText: StateFlow<String> = _toastText.asStateFlow()

    private val _webSession = MutableStateFlow<WebSessionRequest?>(null)
    val webSession: StateFlow<WebSessionRequest?> = _webSession.asStateFlow()

    private val _showLoginModal = MutableStateFlow(false)
    val showLoginModal: StateFlow<Boolean> = _showLoginModal.asStateFlow()
    var loginInitialProvider: String? = null
        private set

    private val _themeId = MutableStateFlow(prefs.themeId)
    val themeId: StateFlow<AppThemeId> = _themeId.asStateFlow()

    private val _followSystemTheme = MutableStateFlow(prefs.followSystemTheme)
    val followSystemTheme: StateFlow<Boolean> = _followSystemTheme.asStateFlow()

    private val _fluidBgEnabled = MutableStateFlow(prefs.fluidBgEnabled)
    val fluidBgEnabled: StateFlow<Boolean> = _fluidBgEnabled.asStateFlow()

    private val _showVolumeSlider = MutableStateFlow(prefs.showVolumeSlider)
    val showVolumeSlider: StateFlow<Boolean> = _showVolumeSlider.asStateFlow()

    private val _sourceMode = MutableStateFlow(prefs.sourceMode)
    val sourceMode: StateFlow<SourceSelectionMode> = _sourceMode.asStateFlow()

    private val _navLayoutMode = MutableStateFlow(prefs.navLayoutMode)
    val navLayoutMode: StateFlow<NavLayoutMode> = _navLayoutMode.asStateFlow()

    private val _navTabOrder = MutableStateFlow(prefs.navTabOrder)
    val navTabOrder: StateFlow<List<NavTabId>> = _navTabOrder.asStateFlow()

    private val _transitionAnimEnabled = MutableStateFlow(prefs.transitionAnimEnabled)
    val transitionAnimEnabled: StateFlow<Boolean> = _transitionAnimEnabled.asStateFlow()

    private val _vinylModeEnabled = MutableStateFlow(prefs.vinylModeEnabled)
    val vinylModeEnabled: StateFlow<Boolean> = _vinylModeEnabled.asStateFlow()

    private val _visualizerEnabled = MutableStateFlow(prefs.visualizerEnabled)
    val visualizerEnabled: StateFlow<Boolean> = _visualizerEnabled.asStateFlow()

    private val _fadeDurationMs = MutableStateFlow(prefs.fadeDurationMs)
    val fadeDurationMs: StateFlow<Long> = _fadeDurationMs.asStateFlow()

    private val _lyricFontScale = MutableStateFlow(prefs.lyricFontScale)
    val lyricFontScale: StateFlow<Float> = _lyricFontScale.asStateFlow()

    private val _tastePreference = MutableStateFlow(prefs.tastePreference)
    val tastePreference: StateFlow<TastePreferenceConfig> = _tastePreference.asStateFlow()

    private val _accounts = MutableStateFlow(prefs.accounts)
    val accounts: StateFlow<List<AccountRecord>> = _accounts.asStateFlow()

    private val _priorityOrder = MutableStateFlow(prefs.priorityOrder)
    val priorityOrder: StateFlow<List<String>> = _priorityOrder.asStateFlow()

    private val _downloadedTracks = MutableStateFlow(prefs.downloadedTracks)
    val downloadedTracks: StateFlow<List<DownloadedTrackRecord>> = _downloadedTracks.asStateFlow()

    private val downloadsDir = File(appContext.filesDir, "downloads").apply { mkdirs() }

    private val _likedSongs = MutableStateFlow(prefs.likedSongs)
    val likedSongs: StateFlow<List<Song>> = _likedSongs.asStateFlow()

    private val _dislikedEntries = MutableStateFlow(prefs.dislikedEntries)
    val dislikedEntries: StateFlow<List<DislikedSongEntry>> = _dislikedEntries.asStateFlow()

    private val _dislikedKeys = MutableStateFlow(prefs.dislikedEntries.map { it.key }.toSet())
    val dislikedKeys: StateFlow<Set<String>> = _dislikedKeys.asStateFlow()

    private val _localPlaylists = MutableStateFlow(prefs.localPlaylists)
    val localPlaylists: StateFlow<List<LocalPlaylist>> = _localPlaylists.asStateFlow()

    private val _playHistory = MutableStateFlow(prefs.playHistory)
    val playHistory: StateFlow<List<PlayHistoryEntry>> = _playHistory.asStateFlow()

    private val _playStats = MutableStateFlow(prefs.playStats)
    val playStats: StateFlow<List<PlayStatEntry>> = _playStats.asStateFlow()

    private val _dailyListenRecords = MutableStateFlow(prefs.dailyListenRecords)
    val dailyListenRecords: StateFlow<List<DailyListenRecord>> = _dailyListenRecords.asStateFlow()

    private val _hourlyListenCounts = MutableStateFlow(prefs.hourlyListenCounts)
    val hourlyListenCounts: StateFlow<List<Int>> = _hourlyListenCounts.asStateFlow()

    private val _pluginSources = MutableStateFlow(prefs.pluginSources)
    val pluginSources: StateFlow<List<String>> = _pluginSources.asStateFlow()

    private val _pickerSong = MutableStateFlow<Song?>(null)
    val pickerSong: StateFlow<Song?> = _pickerSong.asStateFlow()

    private val _batchPickerSongs = MutableStateFlow<List<Song>>(emptyList())
    val batchPickerSongs: StateFlow<List<Song>> = _batchPickerSongs.asStateFlow()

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
        resolveLocalDownload = { key -> resolveDownloadedFile(key) },
        onTrackStarted = { song -> recordTrackStarted(song) },
        onTrackPlayedMs = { song, ms -> recordListenMs(song, ms) },
        onPersistState = { state -> prefs.persistedPlayerState = state }
    ).apply {
        setQuality(prefs.desiredQuality)
        setSourceMode(prefs.sourceMode)
        setFadeDurationMs(prefs.fadeDurationMs)
    }

    init {
        prefs.persistedPlayerState?.let { player.restorePersistedState(it) }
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

    fun openLoginModal(providerId: String? = null) {
        loginInitialProvider = providerId
        _showLoginModal.value = true
    }

    fun dismissLoginModal() {
        _showLoginModal.value = false
        loginInitialProvider = null
    }

    fun dismissWebSession() {
        _webSession.value = null
    }

    fun openPlaylistPicker(song: Song) {
        _batchPickerSongs.value = emptyList()
        _pickerSong.value = song
    }

    fun openBatchPlaylistPicker(songs: List<Song>) {
        if (songs.isEmpty()) return
        _pickerSong.value = null
        _batchPickerSongs.value = songs
    }

    fun closePlaylistPicker() {
        _pickerSong.value = null
        _batchPickerSongs.value = emptyList()
    }

    fun setTheme(id: AppThemeId) {
        prefs.themeId = id
        _themeId.value = id
    }

    fun setFollowSystemTheme(enabled: Boolean) {
        prefs.followSystemTheme = enabled
        _followSystemTheme.value = enabled
    }

    fun setFluidBgEnabled(enabled: Boolean) {
        prefs.fluidBgEnabled = enabled
        _fluidBgEnabled.value = enabled
    }

    fun setShowVolumeSlider(enabled: Boolean) {
        prefs.showVolumeSlider = enabled
        _showVolumeSlider.value = enabled
    }

    fun setSourceMode(mode: SourceSelectionMode) {
        prefs.sourceMode = mode
        _sourceMode.value = mode
        player.setSourceMode(mode)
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

    fun setVisualizerEnabled(enabled: Boolean) {
        prefs.visualizerEnabled = enabled
        _visualizerEnabled.value = enabled
    }

    fun setFadeDurationMs(ms: Long) {
        val safe = ms.coerceIn(0L, 6000L)
        prefs.fadeDurationMs = safe
        _fadeDurationMs.value = safe
        player.setFadeDurationMs(safe)
    }

    fun setLyricFontScale(scale: Float) {
        val safe = scale.coerceIn(0.75f, 1.45f)
        prefs.lyricFontScale = safe
        _lyricFontScale.value = safe
    }

    fun setTastePreference(cfg: TastePreferenceConfig) {
        prefs.tastePreference = cfg
        _tastePreference.value = cfg
        forYouCache = CachedForYouState()
    }

    fun setDesiredQuality(q: AudioQuality) {
        prefs.desiredQuality = q
        player.setQuality(q)
    }

    fun setDesiredQualityAndReload(q: AudioQuality) {
        prefs.desiredQuality = q
        player.setQualityAndReload(q)
    }

    fun setCacheLimitMb(mb: Int) {
        prefs.cacheLimitMb = mb
        cacheManager.setMaxLimitMb(mb)
    }

    fun getMergedPriorityIds(): List<String> {
        val enabledIds = pluginManager.getEnabledPlatforms().map { it.sourceId }
        return prefs.priorityOrder.filter { it in enabledIds } + enabledIds.filter { it !in prefs.priorityOrder }
    }

    fun movePriority(sourceId: String, delta: Int) {
        val merged = getMergedPriorityIds().toMutableList()
        val idx = merged.indexOf(sourceId)
        val target = idx + delta
        if (idx !in merged.indices || target !in merged.indices) return
        val tmp = merged[idx]
        merged[idx] = merged[target]
        merged[target] = tmp
        prefs.priorityOrder = merged
        _priorityOrder.value = merged
    }

    fun reorderPriority(fromIndex: Int, toIndex: Int) {
        val merged = getMergedPriorityIds().toMutableList()
        if (fromIndex !in merged.indices || toIndex !in merged.indices || fromIndex == toIndex) return
        val item = merged.removeAt(fromIndex)
        merged.add(toIndex, item)
        prefs.priorityOrder = merged
        _priorityOrder.value = merged
    }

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

    fun reorderNavTab(fromIndex: Int, toIndex: Int) {
        val list = _navTabOrder.value.toMutableList()
        if (fromIndex !in list.indices || toIndex !in list.indices || fromIndex == toIndex) return
        val item = list.removeAt(fromIndex)
        list.add(toIndex, item)
        prefs.navTabOrder = list
        _navTabOrder.value = list
    }

    fun resetNavTabOrder() {
        val def = NavTabId.DEFAULT_ORDER
        prefs.navTabOrder = def
        _navTabOrder.value = def
        showToast("已恢复默认导航顺序")
    }

    fun resolveDownloadedFile(stableKey: String): File? {
        val rec = _downloadedTracks.value.firstOrNull { it.song.stableKey == stableKey } ?: return null
        val f = File(rec.filePath)
        return if (f.exists() && f.length() > 0L) f else null
    }

    fun isDownloaded(stableKey: String): Boolean = resolveDownloadedFile(stableKey) != null

    fun downloadSong(song: Song) {
        if (isDownloaded(song.stableKey)) {
            showToast("已离线下载：${song.title}")
            return
        }
        scope.launch {
            showToast("开始下载：${song.title}")
            runCatching {
                val quality = player.uiState.value.desiredQuality
                val resolved = pluginManager.resolveAudio(song, quality, emptySet(), player.uiState.value.sourceMode)
                val record = withContext(Dispatchers.IO) {
                    val scheme = ContentDecryption.schemeOfUrl(resolved.url)
                    val key = ContentDecryption.extractAudioKey(resolved.url)
                    val remoteUrl = ContentDecryption.stripFragmentUrl(resolved.url)
                    val res = netProvider.fetch(NetRequest(url = remoteUrl, headers = resolved.headers, timeoutMs = 60_000L))
                    if (res.status !in 200..299) throw IllegalStateException("下载失败：HTTP ${res.status}")
                    val rawBytes = if (res.bodyBase64.isNotEmpty()) HostCrypto.decodeBase64(res.bodyBase64)
                    else (res.bodyText ?: "").toByteArray(Charsets.ISO_8859_1)
                    val plain = if (scheme != null && !key.isNullOrEmpty()) {
                        ContentDecryption.decryptAudio(rawBytes, scheme, key)
                    } else {
                        rawBytes
                    }
                    val ext = AudioContainer.sniff(plain) ?: "mp3"
                    val hash = HostCrypto.encodeHex(HostCrypto.hash("md5", song.stableKey.toByteArray(Charsets.UTF_8))).take(16)
                    val target = File(downloadsDir, "$hash.$ext")
                    target.writeBytes(plain)
                    DownloadedTrackRecord(
                        song = song,
                        filePath = target.absolutePath,
                        sizeBytes = target.length(),
                        quality = resolved.quality.ifBlank { quality.apiValue },
                        downloadedAt = System.currentTimeMillis()
                    )
                }
                val next = listOf(record) + _downloadedTracks.value.filterNot { it.song.stableKey == song.stableKey }
                prefs.downloadedTracks = next
                _downloadedTracks.value = next
                showToast("下载完成：${song.title}")
            }.onFailure { e ->
                pluginManager.log("download", "error", "下载失败 (${song.title})：${e.message}")
                showToast("下载失败：${e.message}")
            }
        }
    }

    fun deleteDownloadedTrack(stableKey: String) {
        val old = _downloadedTracks.value.firstOrNull { it.song.stableKey == stableKey }
        if (old != null) runCatching { File(old.filePath).delete() }
        val next = _downloadedTracks.value.filterNot { it.song.stableKey == stableKey }
        prefs.downloadedTracks = next
        _downloadedTracks.value = next
        showToast("已删除离线文件")
    }

    fun saveAccount(rec: AccountRecord) {
        val next = listOf(rec) + _accounts.value.filterNot { it.provider == rec.provider }
        prefs.accounts = next
        _accounts.value = next
    }

    fun logoutPlatform(sourceId: String) {
        val next = _accounts.value.filterNot { it.provider == sourceId }
        prefs.accounts = next
        _accounts.value = next
        showToast("已退出该平台账号")
    }

    fun exportBackupJson(): String {
        val payload = BackupPayload(
            version = 1,
            exportedAt = System.currentTimeMillis(),
            likedSongs = _likedSongs.value,
            localPlaylists = _localPlaylists.value,
            playStats = _playStats.value,
            dislikedKeys = _dislikedEntries.value.map { it.key },
            pluginSources = _pluginSources.value,
            priorityOrder = _priorityOrder.value,
            navTabOrder = _navTabOrder.value
        )
        return prefs.json.encodeToString(payload)
    }

    fun importBackupJson(raw: String): String {
        val payload = prefs.json.decodeFromString<BackupPayload>(raw.trim().removePrefix("\uFEFF"))
        prefs.likedSongs = payload.likedSongs
        _likedSongs.value = payload.likedSongs
        prefs.localPlaylists = payload.localPlaylists
        _localPlaylists.value = payload.localPlaylists
        prefs.playStats = payload.playStats
        _playStats.value = payload.playStats
        val migratedDisliked = payload.dislikedKeys.map { k ->
            DislikedSongEntry(key = k, signature = songSignature(k.substringAfter(":"), emptyList()), title = k.substringAfter(":"), provider = k.substringBefore(":"))
        }
        prefs.dislikedEntries = migratedDisliked
        _dislikedEntries.value = migratedDisliked
        _dislikedKeys.value = migratedDisliked.map { it.key }.toSet()
        prefs.pluginSources = payload.pluginSources
        _pluginSources.value = payload.pluginSources
        prefs.priorityOrder = payload.priorityOrder
        _priorityOrder.value = payload.priorityOrder
        if (payload.navTabOrder.isNotEmpty()) {
            prefs.navTabOrder = payload.navTabOrder
            _navTabOrder.value = prefs.navTabOrder
        }
        return "已恢复：红心 ${payload.likedSongs.size} · 歌单 ${payload.localPlaylists.size} · 插件源 ${payload.pluginSources.size}"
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

    suspend fun resolveShareUrl(rawText: String): com.coda.android.core.app.ParsedShareLink? {
        val direct = ShareLinkParser.parseMusicShareUrl(rawText)
        if (direct != null) return direct
        val urls = ShareLinkParser.extractUrlsFromShareText(rawText)
        val shortUrl = urls.firstOrNull { ShareLinkParser.isKnownShortMusicUrl(it) } ?: return null
        val res = runCatching { netProvider.fetch(NetRequest(url = shortUrl, timeoutMs = 12_000L, followRedirect = true)) }.getOrNull()
        val finalUrl = res?.url.orEmpty()
        return if (finalUrl.isNotBlank()) ShareLinkParser.parseSingleUrl(finalUrl) else null
    }

    suspend fun importPlaylistFromShareText(rawText: String): String {
        val parsed = resolveShareUrl(rawText) ?: throw IllegalArgumentException("未识别到支持的音乐歌单分享链接")
        if (parsed.kind != ShareResourceKind.PLAYLIST) throw IllegalArgumentException("该链接是${parsed.kind.label}，请选择歌单链接")
        val p = pluginManager.getPlatform(parsed.provider)
            ?: throw IllegalStateException("未激活 ${parsed.provider} 平台插件")
        val (pl, songs) = p.getPlaylistDetail(parsed.id)
        if (songs.isEmpty()) throw IllegalStateException("未拉取到歌单曲目")
        val title = pl?.title?.ifBlank { "导入歌单" } ?: "导入歌单"
        val created = createLocalPlaylist(title)
        addSongsToPlaylist(created.id, songs)
        return "已导入「$title」（${songs.size} 首）"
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
        val sig = songSignature(song)
        val cur = _dislikedEntries.value.toMutableList()
        val idx = cur.indexOfFirst { it.key == song.stableKey || (sig.isNotEmpty() && it.signature == sig) }
        if (idx >= 0) {
            cur.removeAt(idx)
            showToast("已移出不感兴趣")
        } else {
            cur.add(
                0,
                DislikedSongEntry(
                    key = song.stableKey,
                    signature = sig,
                    title = song.title.ifBlank { song.id },
                    artists = song.artists.map { it.name },
                    provider = song.provider,
                    coverUrl = song.coverUrl,
                    dislikedAt = System.currentTimeMillis()
                )
            )
            showToast("已标记不感兴趣")
        }
        prefs.dislikedEntries = cur
        _dislikedEntries.value = cur
        _dislikedKeys.value = cur.map { it.key }.toSet()
    }

    fun removeDislikedByKey(key: String) {
        val next = _dislikedEntries.value.filterNot { it.key == key }
        prefs.dislikedEntries = next
        _dislikedEntries.value = next
        _dislikedKeys.value = next.map { it.key }.toSet()
    }

    fun clearDisliked() {
        prefs.dislikedEntries = emptyList()
        _dislikedEntries.value = emptyList()
        _dislikedKeys.value = emptySet()
        showToast("已清空屏蔽列表")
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

    fun renameLocalPlaylist(playlistId: String, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isEmpty()) return
        val next = _localPlaylists.value.map { if (it.id == playlistId) it.copy(title = clean) else it }
        prefs.localPlaylists = next
        _localPlaylists.value = next
        showToast("已重命名歌单")
    }

    fun removeSongFromLocalPlaylist(playlistId: String, stableKey: String) {
        val next = _localPlaylists.value.map { pl ->
            if (pl.id == playlistId) pl.copy(songs = pl.songs.filterNot { it.stableKey == stableKey }) else pl
        }
        prefs.localPlaylists = next
        _localPlaylists.value = next
        showToast("已从歌单移除")
    }

    fun addSongToPlaylist(playlistId: String, song: Song) = addSongsToPlaylist(playlistId, listOf(song))

    fun addSongsToPlaylist(playlistId: String, songs: List<Song>) {
        if (songs.isEmpty()) return
        var added = 0
        val next = _localPlaylists.value.map { pl ->
            if (pl.id == playlistId) {
                val existing = pl.songs.map { it.stableKey }.toSet()
                val fresh = songs.filter { it.stableKey !in existing }.distinctBy { it.stableKey }
                added = fresh.size
                pl.copy(songs = fresh + pl.songs)
            } else pl
        }
        prefs.localPlaylists = next
        _localPlaylists.value = next
        showToast(if (added > 0) "已添加 $added 首到歌单" else "歌曲已在歌单中")
    }

    fun deleteLocalPlaylist(playlistId: String) {
        val next = _localPlaylists.value.filterNot { it.id == playlistId }
        prefs.localPlaylists = next
        _localPlaylists.value = next
        showToast("已删除本地歌单")
    }

    fun clearHistory() {
        prefs.playHistory = emptyList()
        _playHistory.value = emptyList()
    }

    fun clearStats() {
        prefs.playStats = emptyList()
        _playStats.value = emptyList()
        prefs.dailyListenRecords = emptyList()
        _dailyListenRecords.value = emptyList()
        val zeros = List(24) { 0 }
        prefs.hourlyListenCounts = zeros
        _hourlyListenCounts.value = zeros
    }

    private fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun recordTrackStarted(song: Song) {
        val now = System.currentTimeMillis()
        val hist = (listOf(PlayHistoryEntry(song, now)) +
            _playHistory.value.filterNot { it.song.stableKey == song.stableKey }).take(200)
        prefs.playHistory = hist
        _playHistory.value = hist

        val stats = _playStats.value.toMutableList()
        val idx = stats.indexOfFirst { it.key == song.stableKey }
        if (idx >= 0) {
            val old = stats[idx]
            stats[idx] = old.copy(
                playCount = old.playCount + 1,
                coverUrl = song.coverUrl ?: old.coverUrl,
                albumName = song.album?.name?.ifBlank { old.albumName } ?: old.albumName
            )
        } else {
            stats.add(PlayStatEntry(song.stableKey, song.title, song.artistText, song.provider, song.album?.name ?: "", song.coverUrl, 1, 0L))
        }
        prefs.playStats = stats
        _playStats.value = stats

        val dk = todayKey()
        val daily = _dailyListenRecords.value.toMutableList()
        val di = daily.indexOfFirst { it.dateKey == dk }
        if (di >= 0) daily[di] = daily[di].copy(playCount = daily[di].playCount + 1)
        else daily.add(DailyListenRecord(dk, playCount = 1, listenMs = 0L))
        val trimmedDaily = daily.takeLast(35)
        prefs.dailyListenRecords = trimmedDaily
        _dailyListenRecords.value = trimmedDaily

        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY).coerceIn(0, 23)
        val hourly = _hourlyListenCounts.value.toMutableList()
        hourly[hour] = hourly[hour] + 1
        prefs.hourlyListenCounts = hourly
        _hourlyListenCounts.value = hourly
    }

    private fun recordListenMs(song: Song, ms: Long) {
        val stats = _playStats.value.toMutableList()
        val idx = stats.indexOfFirst { it.key == song.stableKey }
        if (idx >= 0) {
            stats[idx] = stats[idx].copy(listenMs = stats[idx].listenMs + ms)
            prefs.playStats = stats
            _playStats.value = stats
        }
        val dk = todayKey()
        val daily = _dailyListenRecords.value.toMutableList()
        val di = daily.indexOfFirst { it.dateKey == dk }
        if (di >= 0) daily[di] = daily[di].copy(listenMs = daily[di].listenMs + ms)
        else daily.add(DailyListenRecord(dk, playCount = 0, listenMs = ms))
        val trimmed = daily.takeLast(35)
        prefs.dailyListenRecords = trimmed
        _dailyListenRecords.value = trimmed
    }
}
