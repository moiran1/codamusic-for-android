package com.coda.android.core.model

import kotlinx.serialization.Serializable

@Serializable
data class ArtistCredit(
    val id: String? = null,
    val name: String = "",
    val coverUrl: String? = null
)

@Serializable
data class AlbumRef(
    val id: String? = null,
    val name: String = ""
)

@Serializable
data class Song(
    val id: String,
    val provider: String = "",
    val title: String,
    val artists: List<ArtistCredit> = emptyList(),
    val album: AlbumRef? = null,
    val coverUrl: String? = null,
    val durationMs: Long = 0L,
    val vip: Boolean = false,
    val dataJson: String? = null
) {
    val stableKey: String get() = "$provider:$id"
    val artistText: String
        get() = artists.mapNotNull { it.name.takeIf(String::isNotBlank) }.joinToString(" / ")
}

@Serializable
data class Playlist(
    val id: String,
    val provider: String = "",
    val title: String,
    val description: String = "",
    val coverUrl: String? = null,
    val trackCount: Int? = null,
    val creatorName: String? = null,
    val isOwned: Boolean = false,
    val dataJson: String? = null
)

@Serializable
data class Album(
    val id: String,
    val provider: String = "",
    val title: String,
    val description: String = "",
    val coverUrl: String? = null,
    val artists: List<ArtistCredit> = emptyList(),
    val trackCount: Int? = null,
    val publishTime: String? = null
)

@Serializable
data class Artist(
    val id: String,
    val provider: String = "",
    val name: String,
    val description: String = "",
    val coverUrl: String? = null,
    val trackCount: Int? = null,
    val albumCount: Int? = null
)

@Serializable
data class LyricWord(
    val text: String,
    val startMs: Long,
    val durationMs: Long
)

@Serializable
data class TimedLyricLine(
    val startMs: Long,
    val endMs: Long = 0L,
    val text: String,
    val translation: String? = null,
    val romanization: String? = null,
    val words: List<LyricWord> = emptyList()
)

@Serializable
data class LyricsData(
    val lrc: String = "",
    val tlyric: String = "",
    val romalrc: String = "",
    val yrc: String = "",
    val qrc: String = "",
    val krc: String = "",
    val ttml: String = "",
    val lines: List<TimedLyricLine> = emptyList()
)

enum class AudioQuality(val apiValue: String, val label: String) {
    STANDARD("standard", "标准 128k"),
    HIGHER("higher", "较高 192k"),
    EXHIGH("exhigh", "极高 320k"),
    LOSSLESS("lossless", "无损 FLAC"),
    HIRES("hires", "Hi-Res"),
    JYMASTER("jymaster", "超清母带");

    companion object {
        fun fromApi(raw: String?): AudioQuality =
            entries.firstOrNull { it.apiValue.equals(raw, ignoreCase = true) } ?: LOSSLESS
    }
}

enum class SourceSelectionMode(val apiValue: String, val label: String) {
    AUTO("auto", "自动智能"),
    OFFICIAL_ONLY("official", "仅官方插件"),
    LX_ONLY("lx", "仅自定义音源");

    companion object {
        fun fromRaw(raw: String?): SourceSelectionMode =
            entries.firstOrNull { it.apiValue.equals(raw, ignoreCase = true) || it.name.equals(raw, ignoreCase = true) } ?: AUTO
    }
}

enum class PlayMode(val label: String) {
    SEQUENTIAL("顺序播放"),
    SHUFFLE("随机播放"),
    SINGLE("单曲循环");

    fun next(): PlayMode = when (this) {
        SEQUENTIAL -> SHUFFLE
        SHUFFLE -> SINGLE
        SINGLE -> SEQUENTIAL
    }
}

enum class PlaybackStatus {
    IDLE, LOADING, PLAYING, PAUSED, ERROR
}

enum class NavTabId(val label: String, val shortLabel: String) {
    HOME("首页", "首页"),
    FOR_YOU("为你推荐", "推荐"),
    SEARCH("搜索", "搜索"),
    LIBRARY("音乐库", "音乐库"),
    STATS("听歌统计", "统计"),
    SETTINGS("设置", "设置");

    companion object {
        val DEFAULT_ORDER: List<NavTabId> = listOf(HOME, FOR_YOU, SEARCH, LIBRARY, STATS, SETTINGS)
    }
}

enum class NavLayoutMode(val label: String) {
    FLOATING_DOCK("悬浮底栏"),
    SIDEBAR("经典左侧栏");

    companion object {
        fun fromRaw(raw: String?): NavLayoutMode =
            if (raw == "sidebar") SIDEBAR else FLOATING_DOCK
    }
}

enum class AppThemeId(val displayName: String, val description: String = "") {
    CORAL("珊瑚玫红", "经典 Apple Music 质感"),
    MONO("极简纯白", "高对比黑白冷淡风"),
    GLACIER("冰川霓蓝", "通透赛博现代蓝"),
    VIOLET("星夜紫韵", "柔和梦幻电音紫"),
    EMERALD("翡翠微光", "自然静谧翠绿"),
    DAYLIGHT("晴空浅白", "通透日间浅色玻璃");

    companion object {
        fun fromRaw(raw: String?): AppThemeId = when (raw?.trim()?.uppercase()) {
            "MONO" -> MONO
            "GLACIER", "OCEAN" -> GLACIER
            "VIOLET", "AMETHYST" -> VIOLET
            "EMERALD" -> EMERALD
            "DAYLIGHT" -> DAYLIGHT
            "CORAL", "AMBER", "ROSE" -> CORAL
            else -> entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: CORAL
        }
    }
}

@Serializable
data class AccountRecord(
    val provider: String,
    val nickname: String = "",
    val avatarUrl: String = "",
    val userId: String = "",
    val credentialsJson: String = "",
    val membershipName: String = "",
    val isMember: Boolean = false,
    val updatedAt: Long = 0L
)

@Serializable
data class LocalPlaylist(
    val id: String,
    val title: String,
    val description: String = "本地歌单 · 无需登录",
    val songs: List<Song> = emptyList(),
    val createdAt: Long = 0L
)

@Serializable
data class PlayHistoryEntry(
    val song: Song,
    val playedAt: Long
)

@Serializable
data class DiagnosticLogEntry(
    val timestamp: Long,
    val scope: String,
    val level: String,
    val message: String
)

@Serializable
data class PluginSourceDecl(
    val id: String,
    val name: String = "",
    val shortName: String = "",
    val requires: List<String> = emptyList()
)

@Serializable
data class PluginManifest(
    val id: String,
    val name: String,
    val version: String,
    val description: String = "",
    val author: String = "",
    val main: String = "main.js",
    val formatVersion: Int = 1,
    val permissions: List<String> = emptyList(),
    val hosts: List<String> = emptyList(),
    val secrets: List<String> = emptyList(),
    val sources: List<PluginSourceDecl> = emptyList()
)

@Serializable
data class InstalledPluginRecord(
    val manifest: PluginManifest,
    val scriptPath: String,
    val enabled: Boolean = true,
    val approved: Boolean = true,
    val sourceUrl: String = "",
    val installedAt: Long = 0L
)

@Serializable
data class LxScriptRecord(
    val id: String,
    val name: String,
    val version: String = "",
    val author: String = "",
    val description: String = "",
    val scriptPath: String,
    val enabled: Boolean = true,
    val sourceUrl: String = "",
    val installedAt: Long = 0L
)

@Serializable
data class PlayStatEntry(
    val key: String,
    val title: String,
    val artist: String = "",
    val provider: String = "",
    val albumName: String = "",
    val coverUrl: String? = null,
    val playCount: Int = 0,
    val listenMs: Long = 0L
)

@Serializable
data class DislikedSongEntry(
    val key: String,
    val signature: String,
    val title: String,
    val artists: List<String> = emptyList(),
    val provider: String = "",
    val coverUrl: String? = null,
    val dislikedAt: Long = 0L
)

@Serializable
data class TastePreferenceConfig(
    val includeLocalLiked: Boolean = true,
    val dedupLocalLiked: Boolean = true,
    val includePlatformLiked: Boolean = false,
    val dedupPlatformLiked: Boolean = false,
    val useListeningStats: Boolean = true,
    val localPlaylistSeedMode: String = "all",
    val selectedLocalSeedPlaylistIds: List<String> = emptyList(),
    val localPlaylistDedupMode: String = "all",
    val selectedLocalDedupPlaylistIds: List<String> = emptyList(),
    val platformPlaylistSeedMode: String = "none",
    val selectedPlatformSeedPlaylistKeys: List<String> = emptyList(),
    val platformPlaylistDedupMode: String = "none",
    val selectedPlatformDedupPlaylistKeys: List<String> = emptyList(),
    val recallPlatformMode: String = "all",
    val selectedRecallPlatformIds: List<String> = emptyList()
)

@Serializable
data class PersistedPlayerState(
    val queue: List<Song> = emptyList(),
    val currentIndex: Int = -1,
    val positionMs: Long = 0L,
    val playMode: PlayMode = PlayMode.SEQUENTIAL,
    val playbackSpeed: Float = 1f,
    val volume: Float = 1f,
    val desiredQuality: AudioQuality = AudioQuality.LOSSLESS,
    val sourceMode: SourceSelectionMode = SourceSelectionMode.AUTO
)

@Serializable
data class DailyListenRecord(
    val dateKey: String,
    val playCount: Int = 0,
    val listenMs: Long = 0L
)

@Serializable
data class PlatformPlayRankItem(
    val song: Song,
    val playCount: Int = 0,
    val score: Int = 0
)

@Serializable
data class SongComment(
    val id: String,
    val author: String = "用户",
    val avatarUrl: String? = null,
    val content: String = "",
    val likedCount: Int = 0,
    val timeText: String = ""
)

@Serializable
data class DownloadedTrackRecord(
    val song: Song,
    val filePath: String,
    val sizeBytes: Long = 0L,
    val quality: String = "",
    val downloadedAt: Long = 0L
)

@Serializable
data class BackupPayload(
    val version: Int = 1,
    val exportedAt: Long = 0L,
    val likedSongs: List<Song> = emptyList(),
    val localPlaylists: List<LocalPlaylist> = emptyList(),
    val playStats: List<PlayStatEntry> = emptyList(),
    val dislikedKeys: List<String> = emptyList(),
    val pluginSources: List<String> = emptyList(),
    val priorityOrder: List<String> = emptyList(),
    val navTabOrder: List<NavTabId> = NavTabId.DEFAULT_ORDER
)

sealed class DetailRouteTarget(
    open val provider: String,
    open val title: String,
    open val subtitle: String,
    open val coverUrl: String?
) {
    data class PlaylistTarget(
        val playlist: Playlist,
        override val provider: String = playlist.provider,
        override val title: String = playlist.title,
        override val subtitle: String = playlist.description,
        override val coverUrl: String? = playlist.coverUrl
    ) : DetailRouteTarget(provider, title, subtitle, coverUrl)

    data class AlbumTarget(
        val album: Album,
        override val provider: String = album.provider,
        override val title: String = album.title,
        override val subtitle: String = album.description,
        override val coverUrl: String? = album.coverUrl
    ) : DetailRouteTarget(provider, title, subtitle, coverUrl)

    data class ArtistTarget(
        val artist: Artist,
        override val provider: String = artist.provider,
        override val title: String = artist.name,
        override val subtitle: String = artist.description,
        override val coverUrl: String? = artist.coverUrl
    ) : DetailRouteTarget(provider, title, subtitle, coverUrl)

    data class LikedTarget(
        override val provider: String,
        override val title: String,
        override val subtitle: String,
        override val coverUrl: String?,
        val presetSongs: List<Song>
    ) : DetailRouteTarget(provider, title, subtitle, coverUrl)
}

data class WebSessionRequest(
    val title: String = "网页登录",
    val url: String,
    val cookieDomains: List<String> = emptyList(),
    val finishCookies: List<String> = emptyList(),
    val finishUrlPrefixes: List<String> = emptyList(),
    val finishButton: String? = null,
    val userAgent: String? = null,
    val onDone: (cookies: List<Triple<String, String, String>>, finalUrl: String, cancelled: Boolean) -> Unit
)
