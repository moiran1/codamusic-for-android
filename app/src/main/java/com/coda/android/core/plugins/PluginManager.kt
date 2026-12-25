package com.coda.android.core.plugins

import android.content.Context
import com.coda.android.core.crypto.HostCrypto
import com.coda.android.core.model.AudioQuality
import com.coda.android.core.model.DiagnosticLogEntry
import com.coda.android.core.model.InstalledPluginRecord
import com.coda.android.core.model.LxScriptRecord
import com.coda.android.core.model.LyricsData
import com.coda.android.core.model.Song
import com.coda.android.core.model.WebSessionRequest
import com.coda.android.core.net.NetRequest
import com.coda.android.core.net.NetResponse
import com.coda.android.core.net.OkHttpNetProvider
import com.coda.android.core.sandbox.WebViewSandboxHost
import com.coda.android.core.storage.AppPreferences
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

    suspend fun restoreAllAsync() {
        val sem = Semaphore(3)
        for (rec in prefs.installedPlugins) {
            if (!rec.enabled) continue
            runCatching {
                sem.withPermit {
                    activatePluginRecord(rec)
                }
            }.onFailure { e ->
                log(rec.manifest.id, "error", "恢复插件失败：${e.message}")
            }
        }
        for (rec in prefs.lxScripts) {
            if (!rec.enabled) continue
            runCatching {
                sem.withPermit {
                    activateLxRecord(rec)
                }
            }.onFailure { e ->
                log(rec.id, "error", "恢复洛雪音源失败：${e.message}")
            }
        }
        bumpVersion()
    }

    private suspend fun activatePluginRecord(rec: InstalledPluginRecord) {
        val file = File(rec.scriptPath)
        if (!file.exists()) return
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
        for (s in rec.manifest.sources) {
            platforms[s.id] = ScriptPlatform(s.id, s.name.ifBlank { s.id }, rt)
        }
        log(rec.manifest.id, "info", "已激活插件 ${rec.manifest.name} v${rec.manifest.version}")
    }

    private suspend fun activateLxRecord(rec: LxScriptRecord) {
        val file = File(rec.scriptPath)
        if (!file.exists()) return
        val code = file.readText(Charsets.UTF_8)
        val rt = LxRuntime(rec.id, code, sandboxHost, netProvider)
        rt.initialize()
        lxRuntimes.remove(rec.id)?.dispose()
        lxRuntimes[rec.id] = rt
        log(rec.id, "info", "已激活洛雪音源 ${rec.name} (${rt.getPlatforms().joinToString { it.platform }})")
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
        prefs.installedPlugins = prefs.installedPlugins.filterNot { it.manifest.id == pluginId }
        File(pluginsDir, pluginId).deleteRecursively()
        bumpVersion()
    }

    fun removeLxScript(scriptId: String) {
        lxRuntimes.remove(scriptId)?.dispose()
        prefs.lxScripts = prefs.lxScripts.filterNot { it.id == scriptId }
        File(lxDir, "$scriptId.js").delete()
        bumpVersion()
    }

    suspend fun resolveAudio(song: Song, quality: AudioQuality, skipLabels: Set<String>): ResolvedAudioStream {
        val ordered = getEnabledPlatforms()
        val own = ordered.firstOrNull { it.sourceId == song.provider }
        val candidates = if (own != null) listOf(own) + ordered.filter { it.sourceId != own.sourceId } else ordered

        // 1. 优先尝试原生平台插件
        for (p in candidates) {
            if (p.displayName in skipLabels) continue
            runCatching {
                p.getAudioUrl(song, quality)
            }.getOrNull()?.let { return it }
        }

        // 2. 回退尝试洛雪自定义音源（按平台代码映射）
        val lxPlatform = mapToLxPlatform(song.provider)
        val lxQuality = mapToLxQuality(quality)
        for (lx in lxRuntimes.values) {
            if (!lx.isReady) continue
            val label = "LX:${lx.metadata.name.ifBlank { lx.id }}"
            if (label in skipLabels) continue
            if (lx.supportsPlatform(lxPlatform)) {
                val url = runCatching {
                    lx.getMusicUrl(lxPlatform, lxQuality, song.id, song.title, song.artistText, song.album?.name ?: "")
                }.getOrNull()
                if (!url.isNullOrBlank()) {
                    return ResolvedAudioStream(url, emptyMap(), label, lxQuality)
                }
            }
        }
        throw IllegalStateException("未找到可用音源（可导入平台插件或洛雪音源）")
    }

    suspend fun resolveSpecificAudio(sourceId: String, song: Song, quality: AudioQuality): ResolvedAudioStream? {
        if (sourceId.startsWith("lx:")) {
            val id = sourceId.removePrefix("lx:")
            val lx = lxRuntimes[id] ?: return null
            val url = lx.getMusicUrl(mapToLxPlatform(song.provider), mapToLxQuality(quality), song.id, song.title, song.artistText)
            return ResolvedAudioStream(url, emptyMap(), "LX:${lx.metadata.name.ifBlank { lx.id }}", quality.apiValue)
        }
        return platforms[sourceId]?.getAudioUrl(song, quality)
    }

    suspend fun fetchLyrics(song: Song): LyricsData? {
        val ordered = getEnabledPlatforms()
        val own = ordered.firstOrNull { it.sourceId == song.provider }
        val candidates = if (own != null) listOf(own) + ordered.filter { it.sourceId != own.sourceId } else ordered
        for (p in candidates) {
            val res = runCatching { p.getLyrics(song) }.getOrNull()
            if (res != null && res.lines.isNotEmpty()) return res
        }
        return null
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
