package com.coda.android.core.app

import java.net.URLDecoder

enum class ShareResourceKind(val label: String) {
    SONG("歌曲"),
    PLAYLIST("歌单"),
    ALBUM("专辑"),
    ARTIST("歌手")
}

data class ParsedShareLink(
    val provider: String,
    val kind: ShareResourceKind,
    val id: String,
    val originalUrl: String,
    val displayLabel: String
)

/**
 * 1:1 移植自鸿蒙 `ShareLinkParser.ets`：识别网易云 / QQ 音乐 / 酷狗 / 酷我 / Apple Music 分享链接与短链。
 */
object ShareLinkParser {
    private val URL_REGEX = Regex("""https?://[A-Za-z0-9\-._~:/?#\[\]@!$&'()*+,;=%]+""", RegexOption.IGNORE_CASE)

    fun extractUrlsFromShareText(rawText: String): List<String> =
        URL_REGEX.findAll(rawText)
            .map { it.value.trimEnd('.', ',', '!', '?', ';', ':', ')', ']') }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()

    fun isKnownShortMusicUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("163cn.tv/") ||
            lower.contains("c6.y.qq.com/") ||
            lower.contains("t1.kugou.com/") ||
            lower.contains("m.kuwo.cn/newh5app/")
    }

    private fun providerLabel(provider: String): String = when (provider) {
        "netease" -> "网易云音乐"
        "qq" -> "QQ 音乐"
        "kugou" -> "酷狗音乐"
        "kuwo" -> "酷我音乐"
        "applemusic" -> "Apple Music"
        else -> provider
    }

    private fun makeParsed(provider: String, kind: ShareResourceKind, id: String, url: String) =
        ParsedShareLink(provider, kind, id, url, "${providerLabel(provider)} · ${kind.label}")

    private fun getQueryParam(url: String, key: String): String {
        val reg = Regex("""[?&#]${Regex.escape(key)}=([^&#\s]+)""", RegexOption.IGNORE_CASE)
        val raw = reg.find(url)?.groupValues?.getOrNull(1) ?: return ""
        return runCatching { URLDecoder.decode(raw, "UTF-8").trim() }.getOrDefault(raw.trim())
    }

    fun parseMusicShareUrl(rawInput: String): ParsedShareLink? {
        val urls = extractUrlsFromShareText(rawInput)
        for (url in urls) {
            parseSingleUrl(url)?.let { return it }
        }
        return null
    }

    fun parseSingleUrl(url: String): ParsedShareLink? {
        val lower = url.lowercase()
        // 网易云
        if (lower.contains("music.163.com")) {
            val id = getQueryParam(url, "id")
            if (id.isNotBlank()) {
                return when {
                    lower.contains("playlist") -> makeParsed("netease", ShareResourceKind.PLAYLIST, id, url)
                    lower.contains("album") -> makeParsed("netease", ShareResourceKind.ALBUM, id, url)
                    lower.contains("artist") -> makeParsed("netease", ShareResourceKind.ARTIST, id, url)
                    lower.contains("song") -> makeParsed("netease", ShareResourceKind.SONG, id, url)
                    else -> null
                }
            }
        }
        // QQ 音乐
        if (lower.contains("y.qq.com")) {
            Regex("""/playlist/(\d+)""").find(url)?.groupValues?.getOrNull(1)?.let {
                return makeParsed("qq", ShareResourceKind.PLAYLIST, it, url)
            }
            val plId = getQueryParam(url, "id")
            if (lower.contains("playlist") && plId.isNotBlank()) {
                return makeParsed("qq", ShareResourceKind.PLAYLIST, plId, url)
            }
            Regex("""/songDetail/([A-Za-z0-9]+)""").find(url)?.groupValues?.getOrNull(1)?.let {
                return makeParsed("qq", ShareResourceKind.SONG, it, url)
            }
            val songMid = getQueryParam(url, "songmid").ifBlank { getQueryParam(url, "songid") }
            if (songMid.isNotBlank()) return makeParsed("qq", ShareResourceKind.SONG, songMid, url)
            Regex("""/albumDetail/([A-Za-z0-9]+)""").find(url)?.groupValues?.getOrNull(1)?.let {
                return makeParsed("qq", ShareResourceKind.ALBUM, it, url)
            }
            Regex("""/singer/([A-Za-z0-9]+)""").find(url)?.groupValues?.getOrNull(1)?.let {
                return makeParsed("qq", ShareResourceKind.ARTIST, it, url)
            }
        }
        // 酷狗
        if (lower.contains("kugou.com")) {
            val hash = getQueryParam(url, "hash")
            if (hash.isNotBlank()) return makeParsed("kugou", ShareResourceKind.SONG, hash, url)
            Regex("""/special/single/(\d+)""").find(url)?.groupValues?.getOrNull(1)?.let {
                return makeParsed("kugou", ShareResourceKind.PLAYLIST, it, url)
            }
            Regex("""/album/info/(\d+)""").find(url)?.groupValues?.getOrNull(1)?.let {
                return makeParsed("kugou", ShareResourceKind.ALBUM, it, url)
            }
            Regex("""/singer/home/(\d+)""").find(url)?.groupValues?.getOrNull(1)?.let {
                return makeParsed("kugou", ShareResourceKind.ARTIST, it, url)
            }
        }
        // 酷我
        if (lower.contains("kuwo.cn")) {
            Regex("""/play_detail/(\d+)""").find(url)?.groupValues?.getOrNull(1)?.let {
                return makeParsed("kuwo", ShareResourceKind.SONG, it, url)
            }
            Regex("""/playlist_detail/(\d+)""").find(url)?.groupValues?.getOrNull(1)?.let {
                return makeParsed("kuwo", ShareResourceKind.PLAYLIST, it, url)
            }
            Regex("""/album_detail/(\d+)""").find(url)?.groupValues?.getOrNull(1)?.let {
                return makeParsed("kuwo", ShareResourceKind.ALBUM, it, url)
            }
            Regex("""/singer_detail/(\d+)""").find(url)?.groupValues?.getOrNull(1)?.let {
                return makeParsed("kuwo", ShareResourceKind.ARTIST, it, url)
            }
        }
        // Apple Music
        if (lower.contains("music.apple.com")) {
            Regex("""/playlist/[^/]+/(pl\.[A-Za-z0-9\-]+)""").find(url)?.groupValues?.getOrNull(1)?.let {
                return makeParsed("applemusic", ShareResourceKind.PLAYLIST, it, url)
            }
            val trackId = getQueryParam(url, "i")
            if (trackId.isNotBlank()) return makeParsed("applemusic", ShareResourceKind.SONG, trackId, url)
            Regex("""/album/[^/]+/(\d+)""").find(url)?.groupValues?.getOrNull(1)?.let {
                return makeParsed("applemusic", ShareResourceKind.ALBUM, it, url)
            }
            Regex("""/artist/[^/]+/(\d+)""").find(url)?.groupValues?.getOrNull(1)?.let {
                return makeParsed("applemusic", ShareResourceKind.ARTIST, it, url)
            }
        }
        return null
    }
}
