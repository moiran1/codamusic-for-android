package com.coda.android.core.plugins

import com.coda.android.core.crypto.HostCrypto
import com.coda.android.core.decryption.ContentDecryption
import com.coda.android.core.model.AccountRecord
import com.coda.android.core.model.Album
import com.coda.android.core.model.AlbumRef
import com.coda.android.core.model.Artist
import com.coda.android.core.model.ArtistCredit
import com.coda.android.core.model.AudioQuality
import com.coda.android.core.model.LyricsData
import com.coda.android.core.model.PlatformPlayRankItem
import com.coda.android.core.model.Playlist
import com.coda.android.core.model.Song
import com.coda.android.core.model.SongComment
import com.coda.android.core.player.LyricParser
import org.json.JSONArray
import org.json.JSONObject

data class QrChannelInfo(val id: String, val name: String, val prompt: String = "")
data class QrCreateResult(val key: String, val url: String = "", val imageBase64: String = "", val prompt: String = "")
data class QrCheckResult(val status: String, val credentials: Map<String, String>? = null, val nickname: String? = null, val message: String? = null)
data class AuthSessionResult(val credentials: Map<String, String>, val nickname: String? = null)
data class UserProfile(val userId: String, val nickname: String? = null, val avatarUrl: String? = null, val vipType: Int? = null)
data class MembershipInfo(val name: String = "", val isMember: Boolean = false, val profile: UserProfile? = null)

data class ResolvedAudioStream(
    val url: String,
    val headers: Map<String, String>,
    val sourceLabel: String,
    val quality: String = "",
    val isTrial: Boolean = false,
    val durationMs: Long = 0L,
    val bitrate: Int = 0,
    val sizeBytes: Long = 0L
)

data class HomeFeedData(
    val playlists: List<Playlist>,
    val songs: List<Song>,
    val charts: List<Playlist> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList()
)

class ScriptPlatform(
    val sourceId: String,
    val displayName: String,
    private val runtime: PluginRuntime
) {
    fun hasMember(capability: String, member: String): Boolean {
        val info = runtime.getRegisteredSource(sourceId) ?: return false
        return info.capabilities[capability]?.contains(member) == true
    }

    fun canSearch(): Boolean = hasMember("search@1", "searchSongs")
    fun canLogin(): Boolean = hasMember("auth@1", "createQr") ||
        hasMember("auth@1", "sendSmsCode") ||
        hasMember("auth@1", "webLogin") ||
        hasMember("auth@1", "login")
    fun canHome(): Boolean = hasMember("coda.home@1", "getHomeFeed") ||
        hasMember("recommendations@1", "getRecommendedCollections") ||
        hasMember("recommendations@1", "getDailySongs") ||
        hasMember("coda.charts@1", "getToplists") ||
        hasMember("explore@1", "getShelves") ||
        hasMember("recommendations@1", "getRecommendedPlaylists") ||
        hasMember("explore@1", "getPlaylists")

    private suspend fun callObj(capability: String, member: String, args: JSONArray = JSONArray()): JSONObject? {
        val raw = runtime.invokeMember(sourceId, capability, member, args)
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "null") return null
        return try { JSONObject(trimmed) } catch (_: Exception) { null }
    }

    private suspend fun callArr(capability: String, member: String, args: JSONArray = JSONArray()): JSONArray? {
        val raw = runtime.invokeMember(sourceId, capability, member, args)
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "null") return null
        return try {
            if (trimmed.startsWith("[")) JSONArray(trimmed)
            else JSONObject(trimmed).optJSONArray("items")
                ?: JSONObject(trimmed).optJSONArray("songs")
                ?: JSONObject(trimmed).optJSONArray("playlists")
        } catch (_: Exception) {
            null
        }
    }

    suspend fun getHomeFeed(): HomeFeedData {
        if (hasMember("coda.home@1", "getHomeFeed")) {
            val raw = runtime.invokeMember(sourceId, "coda.home@1", "getHomeFeed", JSONArray()).trim()
            if (raw.isNotEmpty() && raw != "null") {
                val parsed = parseHomeFeedRaw(raw)
                if (parsed.playlists.isNotEmpty() || parsed.songs.isNotEmpty()) {
                    return parsed
                }
            }
        }
        val pls = when {
            hasMember("recommendations@1", "getRecommendedCollections") ->
                parsePlaylists(callArr("recommendations@1", "getRecommendedCollections", JSONArray().put(20)))
            hasMember("coda.charts@1", "getToplists") ->
                parsePlaylists(callArr("coda.charts@1", "getToplists"))
            hasMember("recommendations@1", "getRecommendedPlaylists") ->
                parsePlaylists(callArr("recommendations@1", "getRecommendedPlaylists"))
            hasMember("explore@1", "getPlaylists") ->
                parsePlaylists(callArr("explore@1", "getPlaylists"))
            else -> emptyList()
        }
        val songs = when {
            hasMember("recommendations@1", "getDailySongs") ->
                parseSongs(callArr("recommendations@1", "getDailySongs"))
            hasMember("recommendations@1", "getRecommendedSongs") ->
                parseSongs(callArr("recommendations@1", "getRecommendedSongs"))
            else -> emptyList()
        }
        return HomeFeedData(pls, songs)
    }

    private fun parseHomeFeedRaw(raw: String): HomeFeedData {
        val playlists = mutableListOf<Playlist>()
        val songs = mutableListOf<Song>()
        val seenPl = mutableSetOf<String>()
        val seenSong = mutableSetOf<String>()

        fun pushPlaylist(pl: Playlist) {
            if (pl.id.isNotBlank() && seenPl.add(pl.id)) playlists.add(pl)
        }
        fun pushSong(s: Song) {
            if (s.id.isNotBlank() && seenSong.add(s.id)) songs.add(s)
        }
        fun looksLikeSong(o: JSONObject): Boolean =
            o.has("artists") || o.has("durationMs") || o.has("duration") || o.has("album")

        fun parseSectionArray(arr: JSONArray?) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val sec = arr.optJSONObject(i) ?: continue
                val secType = sec.optString("type").ifBlank { sec.optString("kind") }.lowercase()
                val items = sec.optJSONArray("items")
                if (items != null) {
                    for (j in 0 until items.length()) {
                        val item = items.optJSONObject(j) ?: continue
                        if (secType == "songs" || secType == "tracks" || (secType.isEmpty() && looksLikeSong(item))) {
                            parseSingleSong(item)?.let(::pushSong)
                        } else if (secType == "playlists" || secType == "collections" || secType == "charts" || item.has("title")) {
                            pushPlaylist(parsePlaylist(item))
                        }
                    }
                }
                parsePlaylists(sec.optJSONArray("playlists")).forEach(::pushPlaylist)
                parseSongs(sec.optJSONArray("songs")).forEach(::pushSong)
            }
        }

        try {
            if (raw.startsWith("[")) {
                parseSectionArray(JSONArray(raw))
            } else {
                val root = JSONObject(raw)
                parsePlaylists(root.optJSONArray("playlists")).forEach(::pushPlaylist)
                parseSongs(root.optJSONArray("songs")).forEach(::pushSong)
                parseSectionArray(root.optJSONArray("sections"))
                parseSectionArray(root.optJSONArray("shelves"))
                parseSectionArray(root.optJSONArray("items"))

                val reserved = setOf("sections", "shelves", "items", "playlists", "songs")
                for (key in root.keys()) {
                    if (key in reserved) continue
                    val slotArr = root.optJSONArray(key) ?: continue
                    for (j in 0 until slotArr.length()) {
                        val item = slotArr.optJSONObject(j) ?: continue
                        if (looksLikeSong(item)) {
                            parseSingleSong(item)?.let(::pushSong)
                        } else if (item.has("title") || item.has("name")) {
                            pushPlaylist(parsePlaylist(item))
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return HomeFeedData(playlists, songs)
    }

    suspend fun searchSongs(keyword: String, limit: Int = 30, offset: Int = 0): List<Song> {
        if (!hasMember("search@1", "searchSongs")) return emptyList()
        return parseSongs(callArr("search@1", "searchSongs", JSONArray().put(keyword).put(limit).put(offset)))
    }

    suspend fun searchPlaylists(keyword: String, limit: Int = 20, offset: Int = 0): List<Playlist> {
        if (!hasMember("search@1", "searchPlaylists")) return emptyList()
        return parsePlaylists(callArr("search@1", "searchPlaylists", JSONArray().put(keyword).put(limit).put(offset)))
    }

    suspend fun searchAlbums(keyword: String, limit: Int = 20, offset: Int = 0): List<Album> {
        if (!hasMember("search@1", "searchAlbums")) return emptyList()
        return parseAlbums(callArr("search@1", "searchAlbums", JSONArray().put(keyword).put(limit).put(offset)))
    }

    suspend fun searchArtists(keyword: String, limit: Int = 20, offset: Int = 0): List<Artist> {
        if (!hasMember("search@1", "searchArtists")) return emptyList()
        return parseArtistsList(callArr("search@1", "searchArtists", JSONArray().put(keyword).put(limit).put(offset)))
    }

    suspend fun searchSuggest(keyword: String): List<String> {
        val member = when {
            hasMember("search@1", "suggest") -> "suggest"
            hasMember("search@1", "getSuggestions") -> "getSuggestions"
            hasMember("search@1", "searchSuggest") -> "searchSuggest"
            else -> return emptyList()
        }
        val arr = callArr("search@1", member, JSONArray().put(keyword)) ?: return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            when (val item = arr.opt(i)) {
                is String -> item.trim().takeIf(String::isNotEmpty)?.let(out::add)
                is JSONObject -> item.optString("keyword").ifBlank { item.optString("text") }.trim().takeIf(String::isNotEmpty)?.let(out::add)
            }
        }
        return out.distinct().take(10)
    }

    suspend fun getPlaylistDetail(playlist: Playlist): Pair<Playlist?, List<Song>> {
        val obj = when {
            hasMember("catalog@1", "getPlaylistDetail") -> {
                val pObj = JSONObject().put("id", playlist.id).put("title", playlist.title)
                if (!playlist.dataJson.isNullOrBlank()) {
                    try { pObj.put("data", JSONObject(playlist.dataJson)) } catch (_: Exception) {}
                }
                callObj("catalog@1", "getPlaylistDetail", JSONArray().put(pObj))
            }
            hasMember("catalog@1", "getPlaylist") -> callObj("catalog@1", "getPlaylist", JSONArray().put(playlist.id))
            else -> null
        } ?: return Pair(null, emptyList())
        val pl = obj.optJSONObject("playlist")?.let(::parsePlaylist)
        val songs = parseSongs(obj.optJSONArray("songs") ?: obj.optJSONArray("tracks"))
        return Pair(pl, songs)
    }

    suspend fun getPlaylistDetail(playlistId: String): Pair<Playlist?, List<Song>> =
        getPlaylistDetail(Playlist(id = playlistId, provider = sourceId, title = ""))

    suspend fun getAlbumDetail(album: Album): Pair<Album?, List<Song>> {
        val obj = when {
            hasMember("catalog@1", "getAlbumDetail") -> {
                val aObj = JSONObject().put("id", album.id).put("title", album.title)
                callObj("catalog@1", "getAlbumDetail", JSONArray().put(aObj))
            }
            hasMember("catalog@1", "getAlbum") -> callObj("catalog@1", "getAlbum", JSONArray().put(album.id))
            else -> null
        } ?: return Pair(null, emptyList())
        val al = obj.optJSONObject("album")?.let(::parseAlbum)
        val songs = parseSongs(obj.optJSONArray("songs") ?: obj.optJSONArray("tracks"))
        return Pair(al, songs)
    }

    suspend fun getAlbumDetail(albumId: String): Pair<Album?, List<Song>> =
        getAlbumDetail(Album(id = albumId, provider = sourceId, title = ""))

    suspend fun getArtistDetail(artist: Artist): Pair<Artist?, List<Song>> {
        val obj = when {
            hasMember("catalog@1", "getArtistDetail") -> {
                val aObj = JSONObject().put("id", artist.id).put("name", artist.name)
                callObj("catalog@1", "getArtistDetail", JSONArray().put(aObj))
            }
            hasMember("catalog@1", "getArtist") -> callObj("catalog@1", "getArtist", JSONArray().put(artist.id))
            else -> null
        } ?: return Pair(null, emptyList())
        val ar = obj.optJSONObject("artist")?.let(::parseArtist)
        val songs = parseSongs(obj.optJSONArray("songs") ?: obj.optJSONArray("hotSongs"))
        return Pair(ar, songs)
    }

    suspend fun getArtistDetail(artistId: String): Pair<Artist?, List<Song>> =
        getArtistDetail(Artist(id = artistId, provider = sourceId, name = ""))

    suspend fun getAudioUrl(song: Song, quality: AudioQuality): ResolvedAudioStream? {
        val member = when {
            hasMember("playback.audio@1", "getAudioSource") -> "getAudioSource"
            hasMember("playback.audio@1", "getAudioUrl") -> "getAudioUrl"
            else -> return null
        }
        val songJson = songToJson(song)
        val raw = runtime.invokeMember(
            sourceId,
            "playback.audio@1",
            member,
            JSONArray().put(songJson).put(quality.apiValue),
            timeoutMs = 30_000L
        ).trim()
        if (raw.isEmpty() || raw == "null") return null
        return if (raw.startsWith("{")) {
            val obj = JSONObject(raw)
            var url = obj.optString("url")
            if (url.isBlank()) return null
            val encObj = obj.optJSONObject("encryption")
            if (encObj != null) {
                val scheme = encObj.optString("scheme").lowercase()
                val key = encObj.optString("key")
                if ((scheme == "qmc" || scheme == "qishui") && key.isNotBlank()) {
                    url = ContentDecryption.carryingKey(scheme, key, url)
                }
            }
            val headers = linkedMapOf<String, String>()
            obj.optJSONObject("headers")?.let { h ->
                for (k in h.keys()) headers[k] = h.optString(k)
            }
            val durationMs = if (obj.has("durationMs")) obj.optLong("durationMs", 0L) else obj.optLong("duration", 0L)
            val bitrate = obj.optInt("bitrate", 0)
            val sizeBytes = if (obj.has("sizeBytes")) obj.optLong("sizeBytes", 0L) else obj.optLong("size", 0L)
            val isTrial = obj.optBoolean("isTrial", false) || obj.optJSONObject("freeTrialInfo") != null
            ResolvedAudioStream(
                url = url,
                headers = headers,
                sourceLabel = displayName,
                quality = obj.optString("quality", quality.apiValue),
                isTrial = isTrial,
                durationMs = durationMs,
                bitrate = bitrate,
                sizeBytes = sizeBytes
            )
        } else {
            val clean = raw.trim('"')
            if (clean.isBlank()) null else ResolvedAudioStream(clean, emptyMap(), displayName, quality.apiValue)
        }
    }

    suspend fun getLyrics(song: Song): LyricsData? {
        if (!hasMember("lyrics@1", "getLyrics")) return null
        val obj = callObj("lyrics@1", "getLyrics", JSONArray().put(songToJson(song))) ?: return null
        var lrc = obj.optString("lrc")
        var yrc = obj.optString("yrc")
        var qrc = obj.optString("qrc")
        var krc = obj.optString("krc")
        val ttml = obj.optString("ttml")
        val mainObj = obj.optJSONObject("main")
        if (mainObj != null) {
            val fmt = mainObj.optString("format", "yrc").lowercase()
            var text = mainObj.optString("text")
            val encrypted = mainObj.optBoolean("encrypted", false)
            if (text.isNotBlank()) {
                if (encrypted && (fmt == "qrc" || fmt == "krc")) {
                    text = runCatching {
                        ContentDecryption.decryptLyrics(fmt, text) { HostCrypto.inflate(it, "zlib") }
                    }.getOrDefault(text)
                }
                when (fmt) {
                    "yrc" -> if (yrc.isBlank()) yrc = text
                    "qrc" -> if (qrc.isBlank()) qrc = text
                    "krc" -> if (krc.isBlank()) krc = text
                    "lrcx" -> {
                        val decoded = runCatching {
                            ContentDecryption.decryptLyrics("lrcx", text) { HostCrypto.inflate(it, "zlib") }
                        }.getOrDefault(text)
                        if (lrc.isBlank()) lrc = decoded
                    }
                    else -> if (lrc.isBlank()) lrc = text
                }
            }
        }
        val raw = LyricsData(
            lrc = lrc,
            tlyric = obj.optString("translation").ifBlank { obj.optString("tlyric") },
            romalrc = obj.optString("romanization").ifBlank { obj.optString("romalrc") },
            yrc = yrc,
            qrc = qrc,
            krc = krc,
            ttml = ttml
        )
        return raw.copy(lines = LyricParser.parseLyricsData(raw))
    }

    suspend fun getUserPlaylists(): List<Playlist> {
        if (!hasMember("library@1", "getUserPlaylists")) return emptyList()
        return parsePlaylists(callArr("library@1", "getUserPlaylists"))
    }

    suspend fun getLikedSongs(): List<Song> {
        if (!hasMember("library@1", "getLikedSongs")) return emptyList()
        return parseSongs(callArr("library@1", "getLikedSongs"))
    }

    suspend fun getUserAlbums(): List<Album> {
        if (!hasMember("library@1", "getUserAlbums")) return emptyList()
        return parseAlbums(callArr("library@1", "getUserAlbums"))
    }

    suspend fun getFollowedArtists(): List<Artist> {
        if (!hasMember("library@1", "getFollowedArtists")) return emptyList()
        return parseArtistsList(callArr("library@1", "getFollowedArtists"))
    }

    suspend fun getToplists(): List<Playlist> {
        if (!hasMember("coda.charts@1", "getToplists")) return emptyList()
        return parsePlaylists(callArr("coda.charts@1", "getToplists"))
    }

    suspend fun getNewAlbums(limit: Int = 12): List<Album> {
        if (!hasMember("coda.browse@1", "getNewAlbums")) return emptyList()
        return parseAlbums(callArr("coda.browse@1", "getNewAlbums", JSONArray().put(limit).put(0)))
    }

    suspend fun getTopArtists(limit: Int = 12): List<Artist> {
        if (!hasMember("coda.browse@1", "getTopArtists")) return emptyList()
        return parseArtistsList(callArr("coda.browse@1", "getTopArtists", JSONArray().put(limit)))
    }

    suspend fun getPersonalFm(): List<Song> {
        if (!hasMember("recommendations@1", "getPersonalFm")) return emptyList()
        return parseSongs(callArr("recommendations@1", "getPersonalFm"))
    }

    suspend fun getArtistAlbums(artist: Artist, limit: Int = 20): List<Album> {
        if (!hasMember("catalog@1", "getArtistAlbums")) return emptyList()
        val aObj = JSONObject().put("id", artist.id).put("name", artist.name)
        return parseAlbums(callArr("catalog@1", "getArtistAlbums", JSONArray().put(aObj).put(limit).put(0)))
    }

    suspend fun getSimilarArtists(artist: Artist): List<Artist> {
        if (!hasMember("catalog@1", "getSimilarArtists")) return emptyList()
        val aObj = JSONObject().put("id", artist.id).put("name", artist.name)
        return parseArtistsList(callArr("catalog@1", "getSimilarArtists", JSONArray().put(aObj)))
    }

    suspend fun getSimilarSongs(song: Song, limit: Int = 20): List<Song> {
        if (!hasMember("catalog@1", "getSimilarSongs")) return emptyList()
        return parseSongs(callArr("catalog@1", "getSimilarSongs", JSONArray().put(songToJson(song)).put(limit)))
    }

    suspend fun getComments(song: Song, limit: Int = 30): Pair<List<SongComment>, List<SongComment>> {
        if (!hasMember("coda.comments@1", "getComments")) return Pair(emptyList(), emptyList())
        val obj = callObj("coda.comments@1", "getComments", JSONArray().put(songToJson(song)).put("hot").put(limit).put(0))
            ?: return Pair(emptyList(), emptyList())
        val hot = parseComments(obj.optJSONArray("hotComments"))
        val latest = parseComments(obj.optJSONArray("comments") ?: obj.optJSONArray("items"))
        return Pair(hot, latest)
    }

    suspend fun getExploreCategories(): List<String> {
        val member = when {
            hasMember("explore@1", "getCategories") -> "getCategories"
            hasMember("coda.browse@1", "getPlaylistCategories") -> "getPlaylistCategories"
            else -> return emptyList()
        }
        val cap = if (hasMember("explore@1", "getCategories")) "explore@1" else "coda.browse@1"
        val arr = callArr(cap, member) ?: return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            when (val item = arr.opt(i)) {
                is String -> item.trim().takeIf(String::isNotEmpty)?.let(out::add)
                is JSONObject -> item.optString("name").ifBlank { item.optString("title") }.trim().takeIf(String::isNotEmpty)?.let(out::add)
            }
        }
        return out.distinct().take(20)
    }

    suspend fun getCategoryPlaylists(category: String, limit: Int = 12, offset: Int = 0): List<Playlist> {
        val (cap, member) = when {
            hasMember("explore@1", "getPlaylists") -> "explore@1" to "getPlaylists"
            hasMember("coda.browse@1", "getPlaylistsByCategory") -> "coda.browse@1" to "getPlaylistsByCategory"
            else -> return emptyList()
        }
        return parsePlaylists(callArr(cap, member, JSONArray().put(category).put(limit).put(offset)))
    }

    suspend fun getPlatformPlayRank(week: Boolean): List<PlatformPlayRankItem> {
        val type = if (week) "week" else "all"
        val arr = when {
            hasMember("coda.stats@1", "getUserPlayRank") ->
                callArr("coda.stats@1", "getUserPlayRank", JSONArray().put(type))
            hasMember("stats@1", "getPlayRecord") ->
                callArr("stats@1", "getPlayRecord", JSONArray().put(if (week) 1 else 0))
            else -> null
        } ?: return emptyList()
        val out = mutableListOf<PlatformPlayRankItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val sObj = o.optJSONObject("song") ?: o
            val song = parseSingleSong(sObj) ?: continue
            out.add(
                PlatformPlayRankItem(
                    song = song,
                    playCount = o.optInt("playCount", o.optInt("count", 0)),
                    score = o.optInt("score", 0)
                )
            )
        }
        return out
    }

    suspend fun getCloudSongs(limit: Int = 50, offset: Int = 0): List<Song> {
        val arr = when {
            hasMember("library@1", "getCloudSongs") -> callArr("library@1", "getCloudSongs", JSONArray().put(limit).put(offset))
            hasMember("coda.cloud@1", "getCloudTracks") -> callArr("coda.cloud@1", "getCloudTracks", JSONArray().put(limit).put(offset))
            else -> null
        } ?: return emptyList()
        return parseSongs(arr)
    }

    suspend fun subscribePlaylist(playlist: Playlist, subscribe: Boolean): Boolean {
        val member = if (subscribe) "subscribePlaylist" else "unsubscribePlaylist"
        val cap = when {
            hasMember("library@1", member) -> "library@1"
            else -> return false
        }
        runtime.invokeMember(sourceId, cap, member, JSONArray().put(JSONObject().put("id", playlist.id).put("title", playlist.title)))
        return true
    }

    suspend fun subscribeAlbum(album: Album, subscribe: Boolean): Boolean {
        val member = if (subscribe) "subscribeAlbum" else "unsubscribeAlbum"
        if (!hasMember("library@1", member)) return false
        runtime.invokeMember(sourceId, "library@1", member, JSONArray().put(JSONObject().put("id", album.id).put("title", album.title)))
        return true
    }

    suspend fun followArtist(artist: Artist, follow: Boolean): Boolean {
        val member = if (follow) "followArtist" else "unfollowArtist"
        if (!hasMember("library@1", member)) return false
        runtime.invokeMember(sourceId, "library@1", member, JSONArray().put(JSONObject().put("id", artist.id).put("name", artist.name)))
        return true
    }

    fun getQrChannels(): List<QrChannelInfo> {
        val info = runtime.getRegisteredSource(sourceId) ?: return emptyList()
        val raw = info.valuesJsonMap["auth@1"] ?: return emptyList()
        return runCatching {
            val arr = JSONObject(raw).optJSONArray("qrChannels") ?: return emptyList()
            val out = mutableListOf<QrChannelInfo>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                val name = o.optString("name")
                if (id.isNotBlank() && name.isNotBlank()) {
                    out.add(QrChannelInfo(id, name, o.optString("prompt")))
                }
            }
            out
        }.getOrDefault(emptyList())
    }

    private fun jsonObjToStringMap(obj: JSONObject?): Map<String, String> {
        if (obj == null) return emptyMap()
        val out = linkedMapOf<String, String>()
        for (k in obj.keys()) out[k] = obj.optString(k)
        return out
    }

    private fun stringMapToJson(map: Map<String, String>): JSONObject =
        JSONObject().apply { map.forEach { (k, v) -> put(k, v) } }

    suspend fun createQr(channel: String? = null): QrCreateResult {
        val args = if (!channel.isNullOrBlank()) JSONArray().put(channel) else JSONArray()
        val raw = runtime.invokeMember(sourceId, "auth@1", "createQr", args, timeoutMs = 20_000L).trim()
        if (raw.isEmpty() || raw == "null") throw IllegalStateException("插件未返回有效二维码数据")
        val obj = JSONObject(raw)
        val url = obj.optString("url").ifBlank { obj.optString("qrUrl") }
        val img = obj.optString("imageBase64").ifBlank { obj.optString("qrImage") }
        if (url.isBlank() && img.isBlank()) {
            throw IllegalStateException(obj.optString("message").ifBlank { "二维码内容为空" })
        }
        return QrCreateResult(
            key = obj.optString("key"),
            url = url,
            imageBase64 = img,
            prompt = obj.optString("prompt")
        )
    }

    suspend fun checkLogin(key: String): QrCheckResult {
        val obj = callObj("auth@1", "checkLogin", JSONArray().put(key)) ?: return QrCheckResult("error", message = "空响应")
        val creds = obj.optJSONObject("credentials")?.let(::jsonObjToStringMap)
        return QrCheckResult(
            status = obj.optString("status", "error"),
            credentials = creds,
            nickname = obj.optString("nickname").takeIf(String::isNotBlank),
            message = obj.optString("message").takeIf(String::isNotBlank)
        )
    }

    suspend fun sendSmsCode(phone: String, countryCode: String = "86") {
        val req = JSONObject().put("phone", phone).put("countryCode", countryCode)
        runtime.invokeMember(sourceId, "auth@1", "sendSmsCode", JSONArray().put(req))
    }

    suspend fun smsLogin(phone: String, countryCode: String, code: String): AuthSessionResult {
        val req = JSONObject().put("phone", phone).put("countryCode", countryCode).put("code", code)
        val obj = callObj("auth@1", "smsLogin", JSONArray().put(req)) ?: throw IllegalStateException("短信登录返回为空")
        return AuthSessionResult(jsonObjToStringMap(obj.optJSONObject("credentials")), obj.optString("nickname").takeIf(String::isNotBlank))
    }

    suspend fun webLogin(): AuthSessionResult {
        val member = when {
            hasMember("auth@1", "webLogin") -> "webLogin"
            hasMember("auth@1", "login") -> "login"
            else -> throw IllegalStateException("不支持网页登录")
        }
        val raw = runtime.invokeMember(sourceId, "auth@1", member, JSONArray(), timeoutMs = 600_000L).trim()
        if (raw.isEmpty() || raw == "null") throw IllegalStateException("网页登录已取消")
        val obj = JSONObject(raw)
        val creds = obj.optJSONObject("credentials")?.let(::jsonObjToStringMap) ?: emptyMap()
        val nick = obj.optString("nickname").ifBlank { obj.optString("name") }.takeIf(String::isNotBlank)
        return AuthSessionResult(creds, nick)
    }

    suspend fun restoreSession(credentials: Map<String, String>) {
        if (!hasMember("auth@1", "restoreSession")) return
        runtime.invokeMember(sourceId, "auth@1", "restoreSession", JSONArray().put(stringMapToJson(credentials)))
    }

    suspend fun getProfile(credentials: Map<String, String>): UserProfile? {
        if (!hasMember("auth@1", "getProfile")) return null
        val obj = callObj("auth@1", "getProfile", JSONArray().put(stringMapToJson(credentials))) ?: return null
        return UserProfile(
            userId = obj.optString("userId").ifBlank { obj.optString("id") },
            nickname = obj.optString("nickname").ifBlank { obj.optString("name") }.takeIf(String::isNotBlank),
            avatarUrl = obj.optString("avatarUrl").takeIf(String::isNotBlank),
            vipType = if (obj.has("vipType")) obj.optInt("vipType") else null
        )
    }

    suspend fun getMembership(credentials: Map<String, String>): MembershipInfo? {
        if (!hasMember("auth@1", "getMembership")) return null
        val obj = callObj("auth@1", "getMembership", JSONArray().put(stringMapToJson(credentials))) ?: return null
        val profObj = obj.optJSONObject("profile")
        val prof = profObj?.let {
            UserProfile(
                userId = it.optString("userId").ifBlank { it.optString("id") },
                nickname = it.optString("nickname").takeIf(String::isNotBlank),
                avatarUrl = it.optString("avatarUrl").takeIf(String::isNotBlank),
                vipType = if (it.has("vipType")) it.optInt("vipType") else null
            )
        }
        return MembershipInfo(
            name = obj.optString("name"),
            isMember = obj.optBoolean("isMember", false),
            profile = prof
        )
    }

    suspend fun startWebLogin(): AccountRecord? {
        val res = runCatching { webLogin() }.getOrNull() ?: return null
        val prof = runCatching { getProfile(res.credentials) }.getOrNull()
        return AccountRecord(
            provider = sourceId,
            nickname = prof?.nickname ?: res.nickname ?: displayName,
            avatarUrl = prof?.avatarUrl ?: "",
            userId = prof?.userId ?: "",
            credentialsJson = stringMapToJson(res.credentials).toString(),
            updatedAt = System.currentTimeMillis()
        )
    }

    suspend fun getAccountStatus(): AccountRecord? {
        val member = when {
            hasMember("auth@1", "getAccount") -> "getAccount"
            hasMember("auth@1", "getStatus") -> "getStatus"
            else -> return null
        }
        val obj = callObj("auth@1", member) ?: return null
        if (obj.has("loggedIn") && !obj.optBoolean("loggedIn", true)) return null
        val nick = obj.optString("nickname").ifBlank { obj.optString("name") }
        if (nick.isBlank() && obj.optString("userId").isBlank()) return null
        return AccountRecord(
            provider = sourceId,
            nickname = nick.ifBlank { displayName },
            avatarUrl = obj.optString("avatarUrl"),
            userId = obj.optString("userId").ifBlank { obj.optString("id") },
            updatedAt = System.currentTimeMillis()
        )
    }

    private fun parseComments(arr: JSONArray?): List<SongComment> {
        if (arr == null) return emptyList()
        val out = mutableListOf<SongComment>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val userObj = o.optJSONObject("user")
            val author = userObj?.optString("nickname")?.takeIf(String::isNotBlank)
                ?: o.optString("author").ifBlank { "听友" }
            val avatar = userObj?.optString("avatarUrl")?.takeIf(String::isNotBlank)
                ?: o.optString("avatarUrl").takeIf(String::isNotBlank)
            val content = o.optString("content").trim()
            if (content.isEmpty()) continue
            out.add(
                SongComment(
                    id = o.optString("id", "$i"),
                    author = author,
                    avatarUrl = avatar,
                    content = content,
                    likedCount = o.optInt("likedCount", o.optInt("likes", 0)),
                    timeText = o.optString("timeStr").ifBlank { o.optString("timeText") }
                )
            )
        }
        return out
    }

    private fun songToJson(song: Song): JSONObject = JSONObject()
        .put("id", song.id)
        .put("provider", song.provider.ifBlank { sourceId })
        .put("title", song.title)
        .put("artists", JSONArray().apply {
            for (a in song.artists) {
                put(JSONObject().put("name", a.name).apply { a.id?.let { put("id", it) } })
            }
        })
        .apply {
            song.album?.let { put("album", JSONObject().put("name", it.name).apply { it.id?.let { id -> put("id", id) } }) }
            song.coverUrl?.let { put("coverUrl", it) }
            if (song.durationMs > 0) put("durationMs", song.durationMs)
            if (!song.dataJson.isNullOrBlank()) {
                try { put("data", JSONObject(song.dataJson)) } catch (_: Exception) {}
            }
        }

    private fun parseSingleSong(o: JSONObject): Song? {
        val id = o.optString("id")
        if (id.isBlank()) return null
        val artists = parseArtistCredits(o.opt("artists"))
        val album = when (val al = o.opt("album")) {
            is String -> AlbumRef(name = al)
            is JSONObject -> AlbumRef(al.optString("id").takeIf(String::isNotBlank), al.optString("name"))
            else -> null
        }
        return Song(
            id = id,
            provider = o.optString("provider", sourceId).ifBlank { sourceId },
            title = o.optString("title", o.optString("name", "未知歌曲")),
            artists = artists,
            album = album,
            coverUrl = o.optString("coverUrl").ifBlank { o.optString("cover") }.takeIf(String::isNotBlank),
            durationMs = o.optLong("durationMs", o.optLong("duration", 0L)),
            vip = o.optBoolean("vip", false),
            dataJson = o.optJSONObject("data")?.toString()
        )
    }

    private fun parseSongs(arr: JSONArray?): List<Song> {
        if (arr == null) return emptyList()
        val out = mutableListOf<Song>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            parseSingleSong(o)?.let(out::add)
        }
        return out
    }

    private fun parsePlaylists(arr: JSONArray?): List<Playlist> {
        if (arr == null) return emptyList()
        val out = mutableListOf<Playlist>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(parsePlaylist(o))
        }
        return out
    }

    private fun parsePlaylist(o: JSONObject): Playlist = Playlist(
        id = o.optString("id"),
        provider = o.optString("provider", sourceId).ifBlank { sourceId },
        title = o.optString("title", o.optString("name", "歌单")),
        description = o.optString("description", ""),
        coverUrl = o.optString("coverUrl").ifBlank { o.optString("cover") }.takeIf(String::isNotBlank),
        trackCount = if (o.has("trackCount")) o.optInt("trackCount") else null,
        creatorName = o.optString("creatorName").takeIf(String::isNotBlank),
        isOwned = o.optBoolean("isOwned", false),
        dataJson = o.optJSONObject("data")?.toString()
    )

    private fun parseAlbums(arr: JSONArray?): List<Album> {
        if (arr == null) return emptyList()
        val out = mutableListOf<Album>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(parseAlbum(o))
        }
        return out
    }

    private fun parseAlbum(o: JSONObject): Album = Album(
        id = o.optString("id"),
        provider = o.optString("provider", sourceId).ifBlank { sourceId },
        title = o.optString("title", o.optString("name", "专辑")),
        description = o.optString("description", ""),
        coverUrl = o.optString("coverUrl").ifBlank { o.optString("cover") }.takeIf(String::isNotBlank),
        artists = parseArtistCredits(o.opt("artists")),
        trackCount = if (o.has("trackCount")) o.optInt("trackCount") else null,
        publishTime = o.optString("publishTime").takeIf(String::isNotBlank)
    )

    private fun parseArtistsList(arr: JSONArray?): List<Artist> {
        if (arr == null) return emptyList()
        val out = mutableListOf<Artist>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(parseArtist(o))
        }
        return out
    }

    private fun parseArtist(o: JSONObject): Artist = Artist(
        id = o.optString("id"),
        provider = o.optString("provider", sourceId).ifBlank { sourceId },
        name = o.optString("name", "歌手"),
        description = o.optString("description", ""),
        coverUrl = o.optString("coverUrl").ifBlank { o.optString("cover") }.takeIf(String::isNotBlank),
        trackCount = if (o.has("trackCount")) o.optInt("trackCount") else null,
        albumCount = if (o.has("albumCount")) o.optInt("albumCount") else null
    )

    private fun parseArtistCredits(raw: Any?): List<ArtistCredit> = when (raw) {
        is String -> if (raw.isNotBlank()) listOf(ArtistCredit(name = raw)) else emptyList()
        is JSONArray -> (0 until raw.length()).mapNotNull { i ->
            when (val item = raw.opt(i)) {
                is String -> item.takeIf(String::isNotBlank)?.let { ArtistCredit(name = it) }
                is JSONObject -> ArtistCredit(
                    id = item.optString("id").takeIf(String::isNotBlank),
                    name = item.optString("name"),
                    coverUrl = item.optString("coverUrl").takeIf(String::isNotBlank)
                )
                else -> null
            }
        }
        else -> emptyList()
    }
}
