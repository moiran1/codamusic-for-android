package com.coda.android.core.plugins

import android.content.Context
import com.coda.android.core.crypto.HostCrypto
import com.coda.android.core.model.AudioQuality
import com.coda.android.core.model.DiagnosticLogEntry
import com.coda.android.core.model.InstalledPluginRecord
import com.coda.android.core.model.LxScriptRecord
import com.coda.android.core.model.LyricsData
import com.coda.android.core.model.Song
import com.coda.android.core.model.SourceSelectionMode
import com.coda.android.core.model.TimedLyricLine
import com.coda.android.core.model.WebSessionRequest
import com.coda.android.core.net.NetRequest
import com.coda.android.core.net.NetResponse
import com.coda.android.core.net.OkHttpNetProvider
import com.coda.android.core.player.PublicLyricFallback
import com.coda.android.core.sandbox.WebViewSandboxHost
import com.coda.android.core.storage.AppPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

enum class RuntimeRunState { RUNNING, INITIALIZING, ERROR, DISABLED }

data class PluginRuntimeStatus(
    val pluginId: String,
    val state: RuntimeRunState,
    val activeSources: List<String> = emptyList(),
    val lastError: String = ""
)

data class LxRuntimeStatusInfo(
    val scriptId: String,
    val state: RuntimeRunState,
    val platforms: List<LxSourceDecl> = emptyList(),
    val lastError: String = "",
    val lastResolveOk: Boolean? = null,
    val lastResolveMessage: String = ""
)

fun formatLxPlatformsSummary(platforms: List<LxSourceDecl>): String {
    if (platforms.isEmpty()) return ""
    return platforms.joinToString(" · ") { decl ->
        val label = when (decl.platform.lowercase()) {
            "wy" -> "网易"
            "tx" -> "QQ"
            "kg" -> "酷狗"
            "kw" -> "酷我"
            "mg" -> "咪咕"
            else -> decl.name.ifBlank { decl.platform }
        }
        val highest = decl.qualities.lastOrNull().orEmpty()
        if (highest.isNotBlank()) "$label($highest)" else label
    }
}

enum class IncomingImportKind { CODA_PLUGIN, LX_SCRIPT }

internal fun classifyIncomingImport(fileName: String?, bytes: ByteArray): IncomingImportKind {
    val hasZipMagic = bytes.size >= 4 &&
        bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() &&
        bytes[2] == 0x03.toByte() && bytes[3] == 0x04.toByte()
    val lowerName = (fileName ?: "").lowercase()
    return if (hasZipMagic || lowerName.endsWith(".codaplugin") || lowerName.endsWith(".zip")) {
        IncomingImportKind.CODA_PLUGIN
    } else {
        IncomingImportKind.LX_SCRIPT
    }
}

internal fun extractUrlsFromMultilineText(raw: String): List<String> =
    raw.lines()
        .map { it.trim() }
        .filter { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
        .distinct()

data class PluginUpdateCandidate(
    val pluginId: String,
    val pluginName: String,
    val currentVersion: String,
    val latestVersion: String,
    val downloadUrl: String,
    val sourceUrl: String
)

internal fun isNewerVersion(current: String, latest: String): Boolean {
    val cParts = current.trim().removePrefix("v").split(".", "-", "_").mapNotNull { it.toIntOrNull() }
    val lParts = latest.trim().removePrefix("v").split(".", "-", "_").mapNotNull { it.toIntOrNull() }
    val maxLen = maxOf(cParts.size, lParts.size)
    for (i in 0 until maxLen) {
        val c = cParts.getOrElse(i) { 0 }
        val l = lParts.getOrElse(i) { 0 }
        if (l > c) return true
        if (l < c) return false
    }
    return false
}

internal fun scoreSongMatch(target: Song, candidate: Song): Int {
    val tTitle = target.title.trim().lowercase()
    val cTitle = candidate.title.trim().lowercase()
    if (cTitle.isEmpty()) return 0
    var score = when {
        cTitle == tTitle -> 100
        cTitle.contains(tTitle) || tTitle.contains(cTitle) -> 65
        else -> 0
    }
    val tArtist = target.artistText.substringBefore(" /").trim().lowercase()
    val cArtist = candidate.artistText.trim().lowercase()
    if (tArtist.isNotEmpty() && cArtist.contains(tArtist)) score += 35
    if (target.durationMs > 0L && candidate.durationMs > 0L) {
        val diff = kotlin.math.abs(target.durationMs - candidate.durationMs)
        if (diff <= 4_000L) score += 20
        else if (diff <= 10_000L) score += 10
    }
    return score
}

internal fun resolveCrossPlatformMatch(target: Song, candidates: List<Song>): Song? {
    val scored = candidates.map { it to scoreSongMatch(target, it) }.maxByOrNull { it.second }
    return if (scored != null && scored.second >= 60) scored.first else null
}

/**
 * 判断主歌词是否明显为外文歌曲（中文歌绝不触发跨平台找译文的无效等待）。
 */
internal fun looksForeignLyrics(lines: List<TimedLyricLine>): Boolean {
    var hanCount = 0
    var latinCount = 0
    var kanaHangulCount = 0
    for (line in lines.take(40)) {
        for (ch in line.text) {
            when {
                ch.code in 0x4E00..0x9FFF -> hanCount++
                ch in 'a'..'z' || ch in 'A'..'Z' -> latinCount++
                ch.code in 0x3040..0x30FF || ch.code in 0xAC00..0xD7AF -> kanaHangulCount++
            }
        }
    }
    // 只要包含足够日文假名或韩文谚文，直接判定为外文（兼容日文汉字占比偏高的情况）
    if (kanaHangulCount >= 4) return true
    val total = hanCount + latinCount
    return latinCount >= 12 && total > 0 && hanCount.toFloat() / total.toFloat() < 0.25f
}

class PluginManager(
    private val context: Context,
    private val prefs: AppPreferences,
    private val sandboxHost: WebViewSandboxHost,
    private val netProvider: OkHttpNetProvider,
    private val onToast: (String) -> Unit,
    private val onOpenWebSession: (WebSessionRequest) -> Unit
) {
    private val pluginsDir = File(context.filesDir, "plugins").apply { mkdirs() }
    private val lxDir = File(context.filesDir, "lx_scripts").apply { mkdirs() }

    private val pluginRuntimes = ConcurrentHashMap<String, PluginRuntime>()
    private val platforms = ConcurrentHashMap<String, ScriptPlatform>()
    private val lxRuntimes = ConcurrentHashMap<String, LxRuntime>()
    private val pluginStatuses = ConcurrentHashMap<String, PluginRuntimeStatus>()
    private val lxStatuses = ConcurrentHashMap<String, LxRuntimeStatusInfo>()
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lyricsCache = ConcurrentHashMap<String, LyricsData>()
    private val logEntries = CopyOnWriteArrayList<DiagnosticLogEntry>()

    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private val _logs = MutableStateFlow<List<DiagnosticLogEntry>>(emptyList())
    val logs: StateFlow<List<DiagnosticLogEntry>> = _logs.asStateFlow()

    fun log(scope: String, level: String, message: String) {
        logEntries.add(DiagnosticLogEntry(System.currentTimeMillis(), scope, level, message))
        while (logEntries.size > 300) logEntries.removeAt(0)
        _logs.value = logEntries.toList()
    }

    fun clearLogs() {
        logEntries.clear()
        _logs.value = emptyList()
    }

    fun getEnabledPlatforms(): List<ScriptPlatform> {
        val priority = prefs.priorityOrder
        val all = platforms.values.toList()
        return all.sortedBy { p ->
            val idx = priority.indexOf(p.sourceId)
            if (idx >= 0) idx else Int.MAX_VALUE
        }
    }

    fun getPlatform(sourceId: String): ScriptPlatform? = platforms[sourceId]

    fun getLxRuntimes(): List<LxRuntime> = lxRuntimes.values.toList()

    fun getInstalledPlugins(): List<InstalledPluginRecord> = prefs.installedPlugins

    fun getLxScripts(): List<LxScriptRecord> = prefs.lxScripts

    fun getCachedLyrics(song: Song): LyricsData? = lyricsCache[song.stableKey]

    fun getPluginStatus(rec: InstalledPluginRecord): PluginRuntimeStatus {
        pluginStatuses[rec.manifest.id]?.let { return it }
        return when {
            !rec.enabled -> PluginRuntimeStatus(rec.manifest.id, RuntimeRunState.DISABLED)
            pluginRuntimes.containsKey(rec.manifest.id) -> PluginRuntimeStatus(
                rec.manifest.id,
                RuntimeRunState.RUNNING,
                pluginRuntimes[rec.manifest.id]?.listSourceIds().orEmpty()
            )
            else -> PluginRuntimeStatus(rec.manifest.id, RuntimeRunState.INITIALIZING)
        }
    }

    fun getLxStatus(rec: LxScriptRecord): LxRuntimeStatusInfo {
        lxStatuses[rec.id]?.let { return it }
        return when {
            !rec.enabled -> LxRuntimeStatusInfo(rec.id, RuntimeRunState.DISABLED)
            lxRuntimes[rec.id]?.isReady == true -> LxRuntimeStatusInfo(
                rec.id,
                RuntimeRunState.RUNNING,
                lxRuntimes[rec.id]?.getPlatforms().orEmpty()
            )
            else -> LxRuntimeStatusInfo(rec.id, RuntimeRunState.INITIALIZING)
        }
    }

    fun getRunningPluginCount(): Int =
        prefs.installedPlugins.count { getPluginStatus(it).state == RuntimeRunState.RUNNING }

    fun getRunningLxCount(): Int =
        prefs.lxScripts.count { getLxStatus(it).state == RuntimeRunState.RUNNING }

    suspend fun restoreAllAsync() = coroutineScope {
        val allPlugins = prefs.installedPlugins
        val allLx = prefs.lxScripts
        allPlugins.forEach { rec ->
            pluginStatuses[rec.manifest.id] = PluginRuntimeStatus(
                pluginId = rec.manifest.id,
                state = if (rec.enabled) RuntimeRunState.INITIALIZING else RuntimeRunState.DISABLED
            )
        }
        allLx.forEach { rec ->
            lxStatuses[rec.id] = LxRuntimeStatusInfo(
                scriptId = rec.id,
                state = if (rec.enabled) RuntimeRunState.INITIALIZING else RuntimeRunState.DISABLED
            )
        }
        bumpVersion()

        val enabledPlugins = allPlugins.filter { it.enabled }
        val enabledLx = allLx.filter { it.enabled }

        // 并发启动前仅预热一次 WebView 与公共预加载脚本，彻底杜绝并发写入竞态
        if (enabledPlugins.isNotEmpty() || enabledLx.isNotEmpty()) {
            runCatching { sandboxHost.ensureReady() }.onFailure { e ->
                log("sandbox", "error", "沙箱预热失败：${e.message}")
            }
        }
        if (enabledPlugins.isNotEmpty()) {
            runCatching {
                sandboxHost.ensurePreloadCached("plugin_preload", sandboxHost.pluginPreloadScript)
            }.onFailure { e ->
                log("sandbox", "error", "插件预加载脚本缓存失败：${e.message}")
            }
        }
        if (enabledLx.isNotEmpty()) {
            runCatching {
                sandboxHost.ensurePreloadCached("lx_preload", sandboxHost.lxPreloadScript)
            }.onFailure { e ->
                log("sandbox", "error", "洛雪预加载脚本缓存失败：${e.message}")
            }
        }

        val firstHomeNotified = AtomicBoolean(false)
        val sem = Semaphore(4)
        val pluginJobs = enabledPlugins.map { rec ->
            async {
                runCatching {
                    sem.withPermit { activatePluginRecord(rec) }
                    if (rec.manifest.sources.any { platforms[it.id]?.canHome() == true } &&
                        firstHomeNotified.compareAndSet(false, true)
                    ) {
                        bumpVersion()
                    }
                }.onFailure { e ->
                    log(rec.manifest.id, "error", "恢复插件失败：${e.message}")
                }
            }
        }
        val lxJobs = enabledLx.map { rec ->
            async {
                runCatching {
                    sem.withPermit { activateLxRecord(rec) }
                }.onFailure { e ->
                    log(rec.id, "error", "恢复洛雪音源失败：${e.message}")
                }
            }
        }
        (pluginJobs + lxJobs).awaitAll()
        bumpVersion()
    }

    private suspend fun activatePluginRecord(rec: InstalledPluginRecord) {
        val file = File(rec.scriptPath)
        if (!file.exists()) {
            pluginStatuses[rec.manifest.id] = PluginRuntimeStatus(
                pluginId = rec.manifest.id,
                state = RuntimeRunState.ERROR,
                lastError = "插件脚本文件缺失"
            )
            throw IllegalStateException("插件脚本文件缺失")
        }
        pluginStatuses[rec.manifest.id] = PluginRuntimeStatus(
            pluginId = rec.manifest.id,
            state = RuntimeRunState.INITIALIZING
        )
        try {
            val script = file.readText(Charsets.UTF_8)
            val localesFile = File(file.parentFile, "locales.json")
            val locales = if (localesFile.exists()) localesFile.readText(Charsets.UTF_8) else "{}"
            val rt = PluginRuntime(
                context = context,
                manifest = rec.manifest,
                scriptSource = script,
                localesJson = locales,
                sandboxHost = sandboxHost,
                netProvider = netProvider,
                onLog = { pid, lv, msg -> log(pid, lv, msg) },
                onToast = onToast,
                onOpenWebSession = onOpenWebSession
            )
            rt.activate()
            pluginRuntimes.remove(rec.manifest.id)?.dispose()
            pluginRuntimes[rec.manifest.id] = rt
            val activeIds = mutableListOf<String>()
            for (s in rec.manifest.sources) {
                val sp = ScriptPlatform(s.id, s.name.ifBlank { s.id }, rt)
                platforms[s.id] = sp
                activeIds.add(s.id)
                // 冷启动恢复该平台登录会话凭证改为后台异步执行，不阻塞插件激活与首屏加载
                val acc = prefs.accounts.firstOrNull { it.provider == s.id }
                if (acc != null && acc.credentialsJson.isNotBlank() && sp.hasMember("auth@1", "restoreSession")) {
                    bgScope.launch {
                        runCatching {
                            val obj = JSONObject(acc.credentialsJson)
                            val map = linkedMapOf<String, String>()
                            for (k in obj.keys()) map[k] = obj.optString(k)
                            sp.restoreSession(map)
                        }.onFailure { e ->
                            log(s.id, "warn", "恢复登录态失败：${e.message}")
                        }
                    }
                }
            }
            pluginStatuses[rec.manifest.id] = PluginRuntimeStatus(
                pluginId = rec.manifest.id,
                state = RuntimeRunState.RUNNING,
                activeSources = activeIds
            )
            log(rec.manifest.id, "info", "已激活插件 ${rec.manifest.name} v${rec.manifest.version}")
        } catch (e: Exception) {
            pluginStatuses[rec.manifest.id] = PluginRuntimeStatus(
                pluginId = rec.manifest.id,
                state = RuntimeRunState.ERROR,
                lastError = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            )
            throw e
        }
    }

    private suspend fun activateLxRecord(rec: LxScriptRecord) {
        val file = File(rec.scriptPath)
        if (!file.exists()) {
            lxStatuses[rec.id] = LxRuntimeStatusInfo(
                scriptId = rec.id,
                state = RuntimeRunState.ERROR,
                lastError = "洛雪脚本文件缺失"
            )
            throw IllegalStateException("洛雪脚本文件缺失")
        }
        val prev = lxStatuses[rec.id]
        lxStatuses[rec.id] = LxRuntimeStatusInfo(
            scriptId = rec.id,
            state = RuntimeRunState.INITIALIZING,
            lastResolveOk = prev?.lastResolveOk,
            lastResolveMessage = prev?.lastResolveMessage.orEmpty()
        )
        try {
            val code = file.readText(Charsets.UTF_8)
            val rt = LxRuntime(rec.id, code, sandboxHost, netProvider)
            rt.initialize()
            lxRuntimes.remove(rec.id)?.dispose()
            lxRuntimes[rec.id] = rt
            val decls = rt.getPlatforms()
            lxStatuses[rec.id] = LxRuntimeStatusInfo(
                scriptId = rec.id,
                state = RuntimeRunState.RUNNING,
                platforms = decls,
                lastResolveOk = prev?.lastResolveOk,
                lastResolveMessage = prev?.lastResolveMessage.orEmpty()
            )
            log(rec.id, "info", "已激活洛雪音源 ${rec.name} (${decls.joinToString { it.platform }})")
        } catch (e: Exception) {
            lxStatuses[rec.id] = LxRuntimeStatusInfo(
                scriptId = rec.id,
                state = RuntimeRunState.ERROR,
                lastError = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName,
                lastResolveOk = prev?.lastResolveOk,
                lastResolveMessage = prev?.lastResolveMessage.orEmpty()
            )
            throw e
        }
    }

    private fun recordLxResolveStatus(scriptId: String, ok: Boolean, message: String = "") {
        val cur = lxStatuses[scriptId] ?: LxRuntimeStatusInfo(
            scriptId = scriptId,
            state = if (lxRuntimes[scriptId]?.isReady == true) RuntimeRunState.RUNNING else RuntimeRunState.INITIALIZING,
            platforms = lxRuntimes[scriptId]?.getPlatforms().orEmpty()
        )
        lxStatuses[scriptId] = cur.copy(lastResolveOk = ok, lastResolveMessage = message)
        bumpVersion()
    }

    suspend fun installPluginFromBytes(bytes: ByteArray, sourceUrl: String = ""): InstalledPluginRecord {
        val unpacked = withContext(Dispatchers.IO) {
            PluginManifestValidator.unpackCodaPlugin(bytes)
        }
        val dir = File(pluginsDir, unpacked.manifest.id).apply { mkdirs() }
        val scriptFile = File(dir, "main.js")
        val localesFile = File(dir, "locales.json")
        withContext(Dispatchers.IO) {
            scriptFile.writeText(unpacked.scriptSource, Charsets.UTF_8)
            localesFile.writeText(unpacked.localesJson, Charsets.UTF_8)
        }
        val rec = InstalledPluginRecord(
            manifest = unpacked.manifest,
            scriptPath = scriptFile.absolutePath,
            enabled = true,
            approved = true,
            sourceUrl = sourceUrl,
            installedAt = System.currentTimeMillis()
        )
        val next = prefs.installedPlugins.filterNot { it.manifest.id == rec.manifest.id } + rec
        prefs.installedPlugins = next
        activatePluginRecord(rec)
        bumpVersion()
        return rec
    }

    private suspend fun fetchWithRetry(url: String, timeoutMs: Long, attempts: Int = 2): NetResponse {
        var lastError: Exception? = null
        for (attempt in 1..attempts) {
            try {
                return netProvider.fetch(NetRequest(url = url, timeoutMs = timeoutMs))
            } catch (e: Exception) {
                lastError = e
                val level = if (attempt < attempts) "warn" else "error"
                log("net", level, "请求失败 ($attempt/$attempts) $url：${e.javaClass.simpleName}: ${e.message}")
            }
        }
        throw lastError ?: IllegalStateException("网络请求失败：$url")
    }

    suspend fun installPluginFromUrl(url: String): InstalledPluginRecord {
        log("plugin", "info", "开始下载插件：$url")
        val res = fetchWithRetry(url = url, timeoutMs = 45_000L)
        if (res.status !in 200..299) {
            log("plugin", "error", "下载插件 HTTP ${res.status}：$url")
            throw IllegalStateException("下载插件失败：HTTP ${res.status}")
        }
        val bytes = if (res.bodyBase64.isNotEmpty()) HostCrypto.decodeBase64(res.bodyBase64)
        else (res.bodyText ?: "").toByteArray(Charsets.ISO_8859_1)
        return try {
            installPluginFromBytes(bytes, sourceUrl = url)
        } catch (e: Exception) {
            log("plugin", "error", "安装/激活插件失败 ($url)：${e.javaClass.simpleName}: ${e.message}")
            throw e
        }
    }

    suspend fun fetchPluginSourceIndex(indexUrl: String): List<PluginSourceIndexItem> {
        log("plugin", "info", "开始拉取插件源索引：$indexUrl")
        val res = fetchWithRetry(url = indexUrl, timeoutMs = 35_000L)
        if (res.status !in 200..299) {
            log("plugin", "error", "拉取插件源 HTTP ${res.status}：$indexUrl")
            throw IllegalStateException("获取插件源失败：HTTP ${res.status}")
        }
        val text = res.bodyText ?: String(HostCrypto.decodeBase64(res.bodyBase64), Charsets.UTF_8)
        val items = PluginManifestValidator.parsePluginIndex(text)
        log("plugin", "info", "已解析插件源索引 ${items.size} 项：$indexUrl")
        return items
    }

    suspend fun installLxScript(code: String, fallbackName: String = "洛雪音源", sourceUrl: String = ""): LxScriptRecord {
        val cleanCode = code.removePrefix("\uFEFF")
        if (cleanCode.isBlank()) {
            throw IllegalArgumentException("脚本内容为空")
        }
        return try {
            val meta = LxRuntime.parseMetadata(cleanCode)
            val id = "lx_${HostCrypto.encodeHex(HostCrypto.hash("md5", cleanCode.toByteArray(Charsets.UTF_8))).take(10)}"
            val file = File(lxDir, "$id.js")
            withContext(Dispatchers.IO) { file.writeText(cleanCode, Charsets.UTF_8) }
            val rec = LxScriptRecord(
                id = id,
                name = meta.name.ifBlank { fallbackName },
                version = meta.version,
                author = meta.author,
                description = meta.description,
                scriptPath = file.absolutePath,
                enabled = true,
                sourceUrl = sourceUrl,
                installedAt = System.currentTimeMillis()
            )
            val next = prefs.lxScripts.filterNot { it.id == id } + rec
            prefs.lxScripts = next
            activateLxRecord(rec)
            bumpVersion()
            rec
        } catch (e: Exception) {
            log("lx", "error", "导入/激活洛雪音源失败 ($fallbackName)：${e.javaClass.simpleName}: ${e.message}")
            throw e
        }
    }

    suspend fun installLxScriptFromUrl(url: String): LxScriptRecord {
        log("lx", "info", "开始下载洛雪音源：$url")
        val res = fetchWithRetry(url = url, timeoutMs = 35_000L)
        if (res.status !in 200..299) {
            log("lx", "error", "下载洛雪音源 HTTP ${res.status}：$url")
            throw IllegalStateException("下载洛雪音源失败：HTTP ${res.status}")
        }
        val text = res.bodyText ?: String(HostCrypto.decodeBase64(res.bodyBase64), Charsets.UTF_8)
        val fallbackName = url.substringBefore('?').substringBefore('#')
            .substringAfterLast('/')
            .removeSuffix(".js")
            .ifBlank { "洛雪音源" }
        return installLxScript(text, fallbackName = fallbackName, sourceUrl = url)
    }

    fun removePlugin(pluginId: String) {
        val rt = pluginRuntimes.remove(pluginId)
        rt?.listSourceIds()?.forEach { platforms.remove(it) }
        rt?.dispose()
        pluginStatuses.remove(pluginId)
        prefs.installedPlugins = prefs.installedPlugins.filterNot { it.manifest.id == pluginId }
        File(pluginsDir, pluginId).deleteRecursively()
        bumpVersion()
    }

    suspend fun setPluginEnabled(pluginId: String, enabled: Boolean) {
        val list = prefs.installedPlugins.map { rec ->
            if (rec.manifest.id == pluginId) rec.copy(enabled = enabled) else rec
        }
        prefs.installedPlugins = list
        if (enabled) {
            val rec = list.firstOrNull { it.manifest.id == pluginId }
            if (rec != null) {
                try {
                    activatePluginRecord(rec)
                } finally {
                    bumpVersion()
                }
                return
            }
        } else {
            val rt = pluginRuntimes.remove(pluginId)
            rt?.listSourceIds()?.forEach { platforms.remove(it) }
            rt?.dispose()
            pluginStatuses[pluginId] = PluginRuntimeStatus(pluginId, RuntimeRunState.DISABLED)
        }
        bumpVersion()
    }

    suspend fun reloadPlugin(pluginId: String) {
        val rec = prefs.installedPlugins.firstOrNull { it.manifest.id == pluginId } ?: return
        try {
            pluginStatuses[pluginId] = PluginRuntimeStatus(pluginId, RuntimeRunState.INITIALIZING)
            bumpVersion()
            activatePluginRecord(rec)
        } finally {
            bumpVersion()
        }
    }

    suspend fun setLxEnabled(scriptId: String, enabled: Boolean) {
        val list = prefs.lxScripts.map { rec ->
            if (rec.id == scriptId) rec.copy(enabled = enabled) else rec
        }
        prefs.lxScripts = list
        if (enabled) {
            val rec = list.firstOrNull { it.id == scriptId }
            if (rec != null) {
                try {
                    activateLxRecord(rec)
                } finally {
                    bumpVersion()
                }
                return
            }
        } else {
            lxRuntimes.remove(scriptId)?.dispose()
            lxStatuses[scriptId] = LxRuntimeStatusInfo(scriptId, RuntimeRunState.DISABLED)
        }
        bumpVersion()
    }

    suspend fun reloadLxScript(scriptId: String) {
        val rec = prefs.lxScripts.firstOrNull { it.id == scriptId } ?: return
        try {
            lxStatuses[scriptId] = LxRuntimeStatusInfo(scriptId, RuntimeRunState.INITIALIZING)
            bumpVersion()
            activateLxRecord(rec)
        } finally {
            bumpVersion()
        }
    }

    suspend fun checkPluginUpdates(sourceUrls: List<String>): List<PluginUpdateCandidate> {
        val installed = prefs.installedPlugins
        if (installed.isEmpty() || sourceUrls.isEmpty()) return emptyList()
        val found = linkedMapOf<String, PluginUpdateCandidate>()
        for (srcUrl in sourceUrls) {
            val items = runCatching { fetchPluginSourceIndex(srcUrl) }.getOrDefault(emptyList())
            for (item in items) {
                val cur = installed.firstOrNull { it.manifest.id == item.id } ?: continue
                if (item.version.isNotBlank() && isNewerVersion(cur.manifest.version, item.version)) {
                    found[item.id] = PluginUpdateCandidate(
                        pluginId = cur.manifest.id,
                        pluginName = cur.manifest.name,
                        currentVersion = cur.manifest.version,
                        latestVersion = item.version,
                        downloadUrl = item.url,
                        sourceUrl = srcUrl
                    )
                }
            }
        }
        return found.values.toList()
    }

    suspend fun searchCrossPlatformCandidates(song: Song): List<Pair<String, Song>> {
        val query = "${song.title} ${song.artistText.substringBefore(" /")}".trim()
        if (query.isEmpty()) return emptyList()
        val out = mutableListOf<Pair<String, Song>>()
        for (p in getEnabledPlatforms()) {
            if (!p.canSearch()) continue
            val hits = runCatching { p.searchSongs(query, 5) }.getOrDefault(emptyList())
            val best = resolveCrossPlatformMatch(song, hits)
            if (best != null) out.add(p.sourceId to best)
        }
        return out
    }

    fun removeLxScript(scriptId: String) {
        lxRuntimes.remove(scriptId)?.dispose()
        lxStatuses.remove(scriptId)
        prefs.lxScripts = prefs.lxScripts.filterNot { it.id == scriptId }
        File(lxDir, "$scriptId.js").delete()
        bumpVersion()
    }

    suspend fun resolveAudio(
        song: Song,
        quality: AudioQuality,
        skipLabels: Set<String>,
        sourceMode: SourceSelectionMode = SourceSelectionMode.AUTO
    ): ResolvedAudioStream {
        val ordered = getEnabledPlatforms()
        val own = ordered.firstOrNull { it.sourceId == song.provider }
        val candidates = if (own != null) listOf(own) + ordered.filter { it.sourceId != own.sourceId } else ordered

        // 1. 尝试官方/插件平台（LX_ONLY 模式下跳过）
        if (sourceMode != SourceSelectionMode.LX_ONLY) {
            val searchQuery = "${song.title} ${song.artistText.substringBefore(" /")}".trim()
            for (p in candidates) {
                if (p.displayName in skipLabels) continue
                if (p.sourceId == song.provider || song.provider.isBlank()) {
                    withTimeoutOrNull(5_000L) { runCatching { p.getAudioUrl(song, quality) }.getOrNull() }?.let { return it }
                } else if (p.canSearch() && searchQuery.isNotEmpty()) {
                    val matched = withTimeoutOrNull(4_500L) {
                        runCatching {
                            val hits = p.searchSongs(searchQuery, 5)
                            resolveCrossPlatformMatch(song, hits)
                        }.getOrNull()
                    }
                    if (matched != null) {
                        withTimeoutOrNull(5_000L) { runCatching { p.getAudioUrl(matched, quality) }.getOrNull() }?.let { return it }
                    }
                }
            }
        }

        // 2. 回退尝试洛雪自定义音源（OFFICIAL_ONLY 模式下跳过）
        if (sourceMode != SourceSelectionMode.OFFICIAL_ONLY) {
            val lxPlatform = mapToLxPlatform(song.provider)
            val lxQuality = mapToLxQuality(quality)
            for (lx in lxRuntimes.values) {
                if (!lx.isReady) continue
                val label = "LX:${lx.metadata.name.ifBlank { lx.id }}"
                if (label in skipLabels) continue
                if (lx.supportsPlatform(lxPlatform)) {
                    val res = runCatching {
                        lx.getMusicUrl(lxPlatform, lxQuality, song.id, song.title, song.artistText, song.album?.name ?: "")
                    }
                    val url = res.getOrNull()
                    if (!url.isNullOrBlank()) {
                        recordLxResolveStatus(lx.id, true)
                        return ResolvedAudioStream(url, emptyMap(), label, lxQuality)
                    } else {
                        val errMsg = res.exceptionOrNull()?.message?.takeIf { it.isNotBlank() } ?: "返回空链接"
                        recordLxResolveStatus(lx.id, false, errMsg)
                    }
                }
            }
        }
        throw IllegalStateException("未找到可用音源（可导入平台插件或洛雪音源）")
    }

    suspend fun resolveSpecificAudio(sourceId: String, song: Song, quality: AudioQuality): ResolvedAudioStream? {
        if (sourceId.startsWith("lx:")) {
            val id = sourceId.removePrefix("lx:")
            val lx = lxRuntimes[id] ?: return null
            return try {
                val url = lx.getMusicUrl(mapToLxPlatform(song.provider), mapToLxQuality(quality), song.id, song.title, song.artistText)
                if (url.isNotBlank()) {
                    recordLxResolveStatus(lx.id, true)
                    ResolvedAudioStream(url, emptyMap(), "LX:${lx.metadata.name.ifBlank { lx.id }}", quality.apiValue)
                } else {
                    recordLxResolveStatus(lx.id, false, "返回空链接")
                    null
                }
            } catch (e: Exception) {
                recordLxResolveStatus(lx.id, false, e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName)
                throw e
            }
        }
        return platforms[sourceId]?.getAudioUrl(song, quality)
    }

    suspend fun fetchLyrics(song: Song): LyricsData? {
        lyricsCache[song.stableKey]?.let { return it }
        val ordered = getEnabledPlatforms()
        val own = ordered.firstOrNull { it.sourceId == song.provider }

        // 1. 原平台直取：只要拿到有效歌词立刻缓存并返回，绝不因缺译文阻塞首显！
        if (own != null) {
            val res = withTimeoutOrNull(4_000L) {
                runCatching { own.getLyrics(song) }.getOrNull()
            }
            if (res != null && res.lines.isNotEmpty()) {
                lyricsCache[song.stableKey] = res
                return res
            }
        }

        // 2. 原平台无歌词时：并发查最多 3 个可搜索平台 + 公开歌词接口兜底（4s 短超时）
        val query = "${song.title} ${song.artistText.substringBefore(" /")}".trim()
        val crossCandidates = ordered.filter { it.sourceId != own?.sourceId && it.canSearch() && query.isNotEmpty() }.take(3)
        val results = coroutineScope {
            val pluginJobs = crossCandidates.map { p ->
                async {
                    withTimeoutOrNull(4_000L) {
                        val matched = runCatching { resolveCrossPlatformMatch(song, p.searchSongs(query, 5)) }.getOrNull()
                            ?: return@withTimeoutOrNull null
                        runCatching { p.getLyrics(matched) }.getOrNull()
                    }
                }
            }
            val pubJob = async {
                withTimeoutOrNull(4_000L) {
                    runCatching { PublicLyricFallback.fetchFallbackLyrics(song, netProvider) }.getOrNull()
                }
            }
            (pluginJobs + pubJob).awaitAll().filterNotNull().filter { it.lines.isNotEmpty() }
        }
        val best = results.firstOrNull { data -> data.lines.any { !it.translation.isNullOrBlank() } }
            ?: results.firstOrNull()
        if (best != null) {
            lyricsCache[song.stableKey] = best
        }
        return best
    }

    /**
     * 后台静默补译文：仅当主歌词明显为外文且当前没有译文时才触发，绝不拖慢中文歌切歌速度。
     */
    suspend fun fetchTranslationUpgradeIfForeign(song: Song, current: LyricsData): LyricsData? {
        if (current.lines.any { !it.translation.isNullOrBlank() }) return null
        if (!looksForeignLyrics(current.lines)) return null
        val query = "${song.title} ${song.artistText.substringBefore(" /")}".trim()
        val candidates = getEnabledPlatforms().filter { it.sourceId != song.provider && it.canSearch() && query.isNotEmpty() }.take(2)
        val results = coroutineScope {
            val pluginJobs = candidates.map { p ->
                async {
                    withTimeoutOrNull(4_000L) {
                        val matched = runCatching { resolveCrossPlatformMatch(song, p.searchSongs(query, 5)) }.getOrNull()
                            ?: return@withTimeoutOrNull null
                        runCatching { p.getLyrics(matched) }.getOrNull()
                    }
                }
            }
            val pubJob = async {
                withTimeoutOrNull(4_000L) {
                    runCatching { PublicLyricFallback.fetchFallbackLyrics(song, netProvider) }.getOrNull()
                }
            }
            (pluginJobs + pubJob).awaitAll().filterNotNull()
        }
        val upgraded = results.firstOrNull { data -> data.lines.isNotEmpty() && data.lines.any { !it.translation.isNullOrBlank() } }
        if (upgraded != null) {
            lyricsCache[song.stableKey] = upgraded
        }
        return upgraded
    }

    private fun mapToLxPlatform(provider: String): String = when (provider.lowercase()) {
        "netease", "wy" -> "wy"
        "qq", "tx" -> "tx"
        "kugou", "kg" -> "kg"
        "kuwo", "kw", "bodian" -> "kw"
        "migu", "mg" -> "mg"
        else -> "wy"
    }

    private fun mapToLxQuality(q: AudioQuality): String = when (q) {
        AudioQuality.STANDARD -> "128k"
        AudioQuality.HIGHER, AudioQuality.EXHIGH -> "320k"
        AudioQuality.LOSSLESS -> "flac"
        AudioQuality.HIRES, AudioQuality.JYMASTER -> "flac24bit"
    }

    private fun bumpVersion() {
        _version.value = _version.value + 1
    }
}
