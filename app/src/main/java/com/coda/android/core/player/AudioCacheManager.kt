package com.coda.android.core.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.coda.android.core.crypto.HostCrypto
import com.coda.android.core.decryption.AudioContainer
import com.coda.android.core.decryption.ContentDecryption
import com.coda.android.core.net.DEFAULT_BROWSER_USER_AGENT
import com.coda.android.core.net.NetRequest
import com.coda.android.core.net.OkHttpNetProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

private const val PREFETCH_HEAD_BYTES = 512L * 1024L

/**
 * Media3 SimpleCache + CacheDataSource（真·边播边缓，同一条网络流落盘，零双倍流量）。
 * 冷启动直接按持久化上限单次初始化 SimpleCache，避免二次 release/create 导致锁冲突闪退。
 */
@OptIn(UnstableApi::class)
class AudioCacheManager(
    context: Context,
    private val netProvider: OkHttpNetProvider,
    initialLimitMb: Int = 500
) {
    private val appContext = context.applicationContext
    private val streamCacheDir = File(appContext.cacheDir, "media3_stream_cache").apply { mkdirs() }
    private val decryptedDir = File(appContext.cacheDir, "decrypted_playback").apply { mkdirs() }
    private val inflightPrefetches = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var activePrefetchWriter: CacheWriter? = null

    @Volatile
    private var maxLimitMb: Int = initialLimitMb.coerceAtLeast(100)
    private val databaseProvider = StandaloneDatabaseProvider(appContext)
    @Volatile
    private var simpleCache: SimpleCache? = createCacheSafe(maxLimitMb)

    private fun createCacheSafe(limitMb: Int): SimpleCache? {
        val bytes = limitMb.coerceAtLeast(100).toLong() * 1024L * 1024L
        return runCatching {
            SimpleCache(streamCacheDir, LeastRecentlyUsedCacheEvictor(bytes), databaseProvider)
        }.getOrNull()
    }

    fun getMaxLimitMb(): Int = maxLimitMb

    fun setMaxLimitMb(limitMb: Int) {
        val safe = limitMb.coerceAtLeast(100)
        if (safe == maxLimitMb) return
        maxLimitMb = safe
        // 不在播放期间 release() 正在使用的 SimpleCache，避免 ExoPlayer 崩溃；新上限在下次冷启动对 SimpleCache 生效，并立即清理 decryptedDir
        pruneDecryptedDir()
    }

    private fun pruneDecryptedDir() {
        runCatching {
            val maxBytes = maxOf(50L * 1024L * 1024L, maxLimitMb.toLong() * 1024L * 1024L / 4L)
            val files = decryptedDir.listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() } ?: return
            var total = files.sumOf { it.length() }
            for (f in files) {
                if (total <= maxBytes) break
                val len = f.length()
                if (f.delete()) {
                    total -= len
                }
            }
        }
    }

    fun cancelActivePrefetch() {
        runCatching { activePrefetchWriter?.cancel() }
        activePrefetchWriter = null
    }

    fun getCacheBytes(): Long {
        val s1 = runCatching { simpleCache?.cacheSpace ?: 0L }.getOrDefault(0L)
        val s2 = runCatching { decryptedDir.walkTopDown().filter { it.isFile }.sumOf { it.length() } }.getOrDefault(0L)
        return s1 + s2
    }

    fun clearAll() {
        cancelActivePrefetch()
        runCatching {
            simpleCache?.let { cache ->
                cache.keys.toList().forEach { cache.removeResource(it) }
            }
        }
        runCatching { decryptedDir.listFiles()?.forEach { runCatching { it.delete() } } }
    }

    fun buildDataSourceFactory(headers: Map<String, String>): androidx.media3.datasource.DataSource.Factory {
        val mergedHeaders = LinkedHashMap<String, String>()
        mergedHeaders["User-Agent"] = DEFAULT_BROWSER_USER_AGENT
        mergedHeaders.putAll(headers)
        val okFactory = OkHttpDataSource.Factory(netProvider.sharedClient)
            .setDefaultRequestProperties(mergedHeaders)
        val upstream = DefaultDataSource.Factory(appContext, okFactory)
        val cache = simpleCache ?: return upstream
        return CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    /**
     * 预热下一首首段字节（明文流写 SimpleCache 前 512KB，加密流提前解密落盘），全量异常防护绝不影响当前播放。
     */
    suspend fun prefetchHead(rawUrl: String, headers: Map<String, String>, cacheKey: String) = withContext(Dispatchers.IO) {
        if (simpleCache == null) return@withContext
        if (!inflightPrefetches.add(cacheKey)) return@withContext
        try {
            val scheme = ContentDecryption.schemeOfUrl(rawUrl)
            if (scheme != null) {
                prepareUri(rawUrl, headers)
                return@withContext
            }
            val remoteUrl = ContentDecryption.stripFragmentUrl(rawUrl)
            val dataSpec = DataSpec.Builder()
                .setUri(Uri.parse(remoteUrl))
                .setPosition(0L)
                .setLength(PREFETCH_HEAD_BYTES)
                .setKey(cacheKey)
                .build()
            val factory = buildDataSourceFactory(headers) as? CacheDataSource.Factory ?: return@withContext
            val writer = CacheWriter(factory.createDataSource(), dataSpec, null, null)
            activePrefetchWriter = writer
            writer.cache()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // 静默吞掉预热异常，防止后台竞争导致闪退
        } finally {
            activePrefetchWriter = null
            inflightPrefetches.remove(cacheKey)
        }
    }

    /**
     * 预处理音频地址：加密流自动下载解密到本地文件，明文流直接返回给 Media3 CacheDataSource 边播边缓。
     */
    suspend fun prepareUri(url: String, headers: Map<String, String>): Pair<Uri, Boolean> = withContext(Dispatchers.IO) {
        val scheme = ContentDecryption.schemeOfUrl(url)
        val key = ContentDecryption.extractAudioKey(url)
        val remoteUrl = ContentDecryption.stripFragmentUrl(url)

        if (scheme == null || key.isNullOrEmpty()) {
            return@withContext Pair(Uri.parse(remoteUrl), false)
        }

        val digest = HostCrypto.encodeHex(HostCrypto.hash("sha256", "$scheme:$remoteUrl:$key".toByteArray(Charsets.UTF_8)))
        val existing = decryptedDir.listFiles()?.firstOrNull { it.name.startsWith("$digest.") && it.length() > 0 }
        if (existing != null) {
            return@withContext Pair(Uri.fromFile(existing), true)
        }

        val res = netProvider.fetch(NetRequest(url = remoteUrl, headers = headers, timeoutMs = 45_000L))
        val rawBytes = if (res.bodyBase64.isNotEmpty()) HostCrypto.decodeBase64(res.bodyBase64)
        else (res.bodyText ?: "").toByteArray(Charsets.UTF_8)
        val plain = ContentDecryption.decryptAudio(rawBytes, scheme, key)
        val ext = AudioContainer.sniff(plain) ?: "flac"
        val target = File(decryptedDir, "$digest.$ext")
        val tmp = File(decryptedDir, "$digest.$ext.tmp")
        tmp.writeBytes(plain)
        tmp.renameTo(target)
        pruneDecryptedDir()
        Pair(Uri.fromFile(target), true)
    }
}
