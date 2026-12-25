package com.coda.android.core.player

import com.coda.android.core.crypto.HostCrypto
import com.coda.android.core.model.LyricsData
import com.coda.android.core.model.Song
import com.coda.android.core.net.NetRequest
import com.coda.android.core.net.OkHttpNetProvider
import org.json.JSONObject
import java.net.URLEncoder

/**
 * 跨平台公开歌词兜底器（1:1 移植自鸿蒙 `PublicLyricFallback.ets`）：
 * 当原平台插件无歌词或未提供译文时，依次直查网易云公开接口 / 酷狗公开接口并解析。
 */
object PublicLyricFallback {
    private suspend fun fetchText(netProvider: OkHttpNetProvider, url: String, referer: String): String {
        val res = netProvider.fetch(
            NetRequest(
                url = url,
                headers = mapOf("Referer" to referer),
                timeoutMs = 10_000L
            )
        )
        if (res.status !in 200..299) return ""
        return res.bodyText ?: runCatching { String(HostCrypto.decodeBase64(res.bodyBase64), Charsets.UTF_8) }.getOrDefault("")
    }

    suspend fun fetchFallbackLyrics(song: Song, netProvider: OkHttpNetProvider): LyricsData? {
        if (song.provider.equals("netease", ignoreCase = true) && song.id.isNotBlank()) {
            fetchNeteaseById(song.id, netProvider)?.let { return it }
        }
        val query = "${song.title} ${song.artistText.substringBefore(" /")}".trim()
        if (query.isBlank()) return null

        // 1. 尝试酷狗公开搜索 + 歌词
        runCatching { fetchKugouBySearch(query, netProvider) }.getOrNull()?.let { return it }

        // 2. 尝试网易云公开搜索 + 歌词
        runCatching { fetchNeteaseBySearch(query, netProvider) }.getOrNull()?.let { return it }

        return null
    }

    private suspend fun fetchNeteaseById(songId: String, netProvider: OkHttpNetProvider): LyricsData? {
        val id = URLEncoder.encode(songId, "UTF-8")
        val rawV1 = runCatching {
            fetchText(
                netProvider,
                "https://music.163.com/api/song/lyric/v1?id=$id&lv=0&kv=0&tv=0&rv=0&yv=0&ytv=0&yrv=0",
                "https://music.163.com/"
            )
        }.getOrDefault("")
        var obj = rawV1.takeIf(String::isNotBlank)?.let { runCatching { JSONObject(it) }.getOrNull() }
        val hasV1 = obj != null && (
            obj.optJSONObject("yrc")?.optString("lyric").orEmpty().isNotBlank() ||
                obj.optJSONObject("lrc")?.optString("lyric").orEmpty().isNotBlank()
            )
        if (!hasV1) {
            val rawLegacy = runCatching {
                fetchText(
                    netProvider,
                    "https://music.163.com/api/song/lyric?id=$id&lv=-1&kv=-1&tv=-1&rv=-1&yv=-1&ytv=-1&yrv=-1",
                    "https://music.163.com/"
                )
            }.getOrDefault("")
            obj = rawLegacy.takeIf(String::isNotBlank)?.let { runCatching { JSONObject(it) }.getOrNull() }
        }
        if (obj == null) return null

        val yrc = obj.optJSONObject("yrc")?.optString("lyric").orEmpty().trim()
        val lrc = obj.optJSONObject("lrc")?.optString("lyric").orEmpty().trim()
        val ytlrc = obj.optJSONObject("ytlrc")?.optString("lyric").orEmpty().trim()
        val tlyric = obj.optJSONObject("tlyric")?.optString("lyric").orEmpty().trim()
        val yromalrc = obj.optJSONObject("yromalrc")?.optString("lyric").orEmpty().trim()
        val romalrc = obj.optJSONObject("romalrc")?.optString("lyric").orEmpty().trim()
        if (yrc.isBlank() && lrc.isBlank()) return null

        val rawData = LyricsData(
            lrc = lrc,
            yrc = yrc,
            tlyric = ytlrc.ifBlank { tlyric },
            romalrc = yromalrc.ifBlank { romalrc }
        )
        val lines = LyricParser.parseLyricsData(rawData)
        return if (lines.isNotEmpty()) rawData.copy(lines = lines) else null
    }

    private suspend fun fetchNeteaseBySearch(query: String, netProvider: OkHttpNetProvider): LyricsData? {
        val kw = URLEncoder.encode(query, "UTF-8")
        val raw = fetchText(
            netProvider,
            "https://music.163.com/api/search/get/web?s=$kw&type=1&limit=3",
            "https://music.163.com/"
        )
        if (raw.isBlank()) return null
        val songs = JSONObject(raw).optJSONObject("result")?.optJSONArray("songs") ?: return null
        val firstId = songs.optJSONObject(0)?.optString("id").orEmpty()
        if (firstId.isBlank()) return null
        return fetchNeteaseById(firstId, netProvider)
    }

    private suspend fun fetchKugouBySearch(query: String, netProvider: OkHttpNetProvider): LyricsData? {
        val kw = URLEncoder.encode(query, "UTF-8")
        val searchRaw = fetchText(
            netProvider,
            "https://lyrics.kugou.com/search?ver=1&man=yes&client=pc&keyword=$kw&duration=",
            "https://www.kugou.com/"
        )
        if (searchRaw.isBlank()) return null
        val candidates = JSONObject(searchRaw).optJSONArray("candidates") ?: return null
        if (candidates.length() == 0) return null
        val first = candidates.optJSONObject(0) ?: return null
        val id = first.optString("id")
        val accesskey = first.optString("accesskey")
        if (id.isBlank() || accesskey.isBlank()) return null

        val dlRaw = fetchText(
            netProvider,
            "https://lyrics.kugou.com/download?ver=1&client=pc&id=$id&accesskey=$accesskey&fmt=lrc&charset=utf8",
            "https://www.kugou.com/"
        )
        if (dlRaw.isBlank()) return null
        val contentB64 = JSONObject(dlRaw).optString("content")
        if (contentB64.isBlank()) return null
        val lrcText = String(HostCrypto.decodeBase64(contentB64), Charsets.UTF_8).trim()
        if (lrcText.isBlank()) return null
        val rawData = LyricsData(lrc = lrcText)
        val lines = LyricParser.parseLyricsData(rawData)
        return if (lines.isNotEmpty()) rawData.copy(lines = lines) else null
    }
}
