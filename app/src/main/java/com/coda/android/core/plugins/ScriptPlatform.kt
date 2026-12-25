package com.coda.android.core.plugins

import com.coda.android.core.model.Album
import com.coda.android.core.model.AlbumRef
import com.coda.android.core.model.Artist
import com.coda.android.core.model.ArtistCredit
import com.coda.android.core.model.AudioQuality
import com.coda.android.core.model.LyricsData
import com.coda.android.core.model.Playlist
import com.coda.android.core.model.Song
import com.coda.android.core.player.LyricParser
import org.json.JSONArray
import org.json.JSONObject

data class ResolvedAudioStream(
    val url: String,
    val headers: Map<String, String>,
    val sourceLabel: String,
    val quality: String = ""
)

data class HomeFeedData(
    val playlists: List<Playlist>,
    val songs: List<Song>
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
    fun canLogin(): Boolean = hasMember("auth@1", "login") || hasMember("auth@1", "webLogin")
    fun canHome(): Boolean = hasMember("coda.home@1", "getHomeFeed") ||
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
            val obj = callObj("coda.home@1", "getHomeFeed")
            if (obj != null) {
                return HomeFeedData(
                    playlists = parsePlaylists(obj.optJSONArray("playlists")),
                    songs = parseSongs(obj.optJSONArray("songs"))
                )
            }
        }
        val pls = if (hasMember("recommendations@1", "getRecommendedPlaylists")) {
            parsePlaylists(callArr("recommendations@1", "getRecommendedPlaylists"))
        } else if (hasMember("explore@1", "getPlaylists")) {
            parsePlaylists(callArr("explore@1", "getPlaylists"))
        } else {
            emptyList()
        }
        val songs = if (hasMember("recommendations@1", "getRecommendedSongs")) {
            parseSongs(callArr("recommendations@1", "getRecommendedSongs"))
        } else {
            emptyList()
        }
        return HomeFeedData(pls, songs)
    }

    suspend fun searchSongs(keyword: String, limit: Int = 30): List<Song> {
        if (!hasMember("search@1", "searchSongs")) return emptyList()
        return parseSongs(callArr("search@1", "searchSongs", JSONArray().put(keyword).put(limit).put(0)))
    }

    suspend fun searchPlaylists(keyword: String, limit: Int = 20): List<Playlist> {
        if (!hasMember("search@1", "searchPlaylists")) return emptyList()
        return parsePlaylists(callArr("search@1", "searchPlaylists", JSONArray().put(keyword).put(limit).put(0)))
    }

    suspend fun searchAlbums(keyword: String, limit: Int = 20): List<Album> {
        if (!hasMember("search@1", "searchAlbums")) return emptyList()
        return parseAlbums(callArr("search@1", "searchAlbums", JSONArray().put(keyword).put(limit).put(0)))
    }

    suspend fun searchArtists(keyword: String, limit: Int = 20): List<Artist> {
        if (!hasMember("search@1", "searchArtists")) return emptyList()
        return parseArtistsList(callArr("search@1", "searchArtists", JSONArray().put(keyword).put(limit).put(0)))
    }

    suspend fun getPlaylistDetail(playlistId: String): Pair<Playlist?, List<Song>> {
        if (!hasMember("catalog@1", "getPlaylist")) return Pair(null, emptyList())
        val obj = callObj("catalog@1", "getPlaylist", JSONArray().put(playlistId)) ?: return Pair(null, emptyList())
        val pl = obj.optJSONObject("playlist")?.let(::parsePlaylist)
        val songs = parseSongs(obj.optJSONArray("songs") ?: obj.optJSONArray("tracks"))
        return Pair(pl, songs)
    }

    suspend fun getAlbumDetail(albumId: String): Pair<Album?, List<Song>> {
        if (!hasMember("catalog@1", "getAlbum")) return Pair(null, emptyList())
        val obj = callObj("catalog@1", "getAlbum", JSONArray().put(albumId)) ?: return Pair(null, emptyList())
        val al = obj.optJSONObject("album")?.let(::parseAlbum)
        val songs = parseSongs(obj.optJSONArray("songs") ?: obj.optJSONArray("tracks"))
        return Pair(al, songs)
    }

    suspend fun getArtistDetail(artistId: String): Pair<Artist?, List<Song>> {
        if (!hasMember("catalog@1", "getArtist")) return Pair(null, emptyList())
        val obj = callObj("catalog@1", "getArtist", JSONArray().put(artistId)) ?: return Pair(null, emptyList())
        val ar = obj.optJSONObject("artist")?.let(::parseArtist)
        val songs = parseSongs(obj.optJSONArray("songs") ?: obj.optJSONArray("hotSongs"))
        return Pair(ar, songs)
    }

    suspend fun getAudioUrl(song: Song, quality: AudioQuality): ResolvedAudioStream? {
        if (!hasMember("playback.audio@1", "getAudioUrl")) return null
        val songJson = songToJson(song)
        val raw = runtime.invokeMember(
            sourceId,
            "playback.audio@1",
            "getAudioUrl",
            JSONArray().put(songJson).put(quality.apiValue),
            timeoutMs = 30_000L
        ).trim()
        if (raw.isEmpty() || raw == "null") return null
        return if (raw.startsWith("{")) {
            val obj = JSONObject(raw)
            val url = obj.optString("url")
            if (url.isBlank()) return null
            val headers = linkedMapOf<String, String>()
            obj.optJSONObject("headers")?.let { h ->
                for (k in h.keys()) headers[k] = h.optString(k)
            }
            ResolvedAudioStream(url, headers, displayName, obj.optString("quality", quality.apiValue))
        } else {
            val clean = raw.trim('"')
            if (clean.isBlank()) null else ResolvedAudioStream(clean, emptyMap(), displayName, quality.apiValue)
        }
    }

    suspend fun getLyrics(song: Song): LyricsData? {
        if (!hasMember("lyrics@1", "getLyrics")) return null
        val obj = callObj("lyrics@1", "getLyrics", JSONArray().put(songToJson(song))) ?: return null
        val raw = LyricsData(
            lrc = obj.optString("lrc"),
            tlyric = obj.optString("tlyric").ifBlank { obj.optString("translation") },
            romalrc = obj.optString("romalrc").ifBlank { obj.optString("romanization") },
            yrc = obj.optString("yrc"),
            qrc = obj.optString("qrc"),
            krc = obj.optString("krc"),
            ttml = obj.optString("ttml")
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
        }

    private fun parseSongs(arr: JSONArray?): List<Song> {
        if (arr == null) return emptyList()
        val out = mutableListOf<Song>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isBlank()) continue
            val artists = parseArtistCredits(o.opt("artists"))
            val album = when (val al = o.opt("album")) {
                is String -> AlbumRef(name = al)
                is JSONObject -> AlbumRef(al.optString("id").takeIf(String::isNotBlank), al.optString("name"))
                else -> null
            }
            out.add(
                Song(
                    id = id,
                    provider = o.optString("provider", sourceId).ifBlank { sourceId },
                    title = o.optString("title", o.optString("name", "未知歌曲")),
                    artists = artists,
                    album = album,
                    coverUrl = o.optString("coverUrl").ifBlank { o.optString("cover") }.takeIf(String::isNotBlank),
                    durationMs = o.optLong("durationMs", o.optLong("duration", 0L)),
                    vip = o.optBoolean("vip", false)
                )
            )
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
        isOwned = o.optBoolean("isOwned", false)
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
