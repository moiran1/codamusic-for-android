package com.coda.android.core.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.coda.android.core.crypto.HostCrypto
import com.coda.android.core.decryption.AudioContainer
import com.coda.android.core.decryption.ContentDecryption
import com.coda.android.core.net.DEFAULT_BROWSER_USER_AGENT
import com.coda.android.core.net.NetRequest
import com.coda.android.core.net.OkHttpNetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Media3 SimpleCache + CacheDataSource（真·边播边缓，同一条网络流落盘，零双倍流量）。
 * 同时支持 QQ / 汽水加密音频本地解密缓存。
 */
@OptIn(UnstableApi::class)
class AudioCacheManager(
    context: Context,
    private val netProvider: OkHttpNetProvider
) {
    private val appContext = context.applicationContext
    private val streamCacheDir = File(appContext.cacheDir, "media3_stream_cache").apply { mkdirs() }
    private val decryptedDir = File(appContext.cacheDir, "decrypted_playback").apply { mkdirs() }

    @Volatile
    private var maxLimitMb: Int = 500
    private val databaseProvider = StandaloneDatabaseProvider(appContext)
    private var simpleCache: SimpleCache = createCache(maxLimitMb)

    private fun createCache(limitMb: Int): SimpleCache {
        val bytes = limitMb.coerceAtLeast(100).toLong() * 1024L * 1024L
        return SimpleCache(streamCacheDir, LeastRecentlyUsedCacheEvictor(bytes), databaseProvider)
    }

    fun getMaxLimitMb(): Int = maxLimitMb

    fun setMaxLimitMb(limitMb: Int) {
        val safe = limitMb.coerceAtLeast(100)
        if (safe == maxLimitMb) return
        maxLimitMb = safe
        try {
            simpleCache.release()
        } catch (_: Exception) {
        }
        simpleCache = createCache(safe)
    }

    fun getCacheBytes(): Long {
        val s1 = runCatching { simpleCache.cacheSpace }.getOrDefault(0L)
        val s2 = decryptedDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        return s1 + s2
    }

    fun clearAll() {
        runCatching {
            simpleCache.keys.toList().forEach { simpleCache.removeResource(it) }
        }
        decryptedDir.listFiles()?.forEach { runCatching { it.delete() } }
    }

    fun buildDataSourceFactory(headers: Map<String, String>): CacheDataSource.Factory {
        val mergedHeaders = LinkedHashMap<String, String>()
        mergedHeaders["User-Agent"] = DEFAULT_BROWSER_USER_AGENT
        mergedHeaders.putAll(headers)
        val okFactory = OkHttpDataSource.Factory(netProvider.sharedClient)
            .setDefaultRequestProperties(mergedHeaders)
        val upstream = DefaultDataSource.Factory(appContext, okFactory)
        return CacheDataSource.Factory()
            .setCache(simpleCache)
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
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
        Pair(Uri.fromFile(target), true)
    }
}
