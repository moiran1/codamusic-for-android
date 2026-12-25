package com.coda.android.core.app

import com.coda.android.core.model.DislikedSongEntry
import com.coda.android.core.model.Song
import com.coda.android.core.model.TastePreferenceConfig

const val TASTE_MODE_LOCAL = "local"
const val TASTE_MODE_HYBRID = "hybrid"
const val TASTE_MODE_PLATFORM = "platform"

/**
 * 1:1 移植自鸿蒙 `LocalTasteRecommender.ets`：跨平台歌名+歌手签名、逐歌单「参考 / 去重」配置与不感兴趣过滤。
 */
fun normalizeTasteText(raw: String): String =
    raw.trim().lowercase()
        .replace(Regex("\\([^)]*\\)"), "")
        .replace(Regex("（[^）]*）"), "")
        .replace(Regex("[\\s·\\-_,./，。、]+"), "")

fun songSignature(title: String, artists: List<String>): String {
    val t = normalizeTasteText(title)
    val a = artists.firstOrNull { it.isNotBlank() }?.substringBefore(" /")?.let(::normalizeTasteText).orEmpty()
    return if (a.isNotEmpty()) "$t|$a" else t
}

fun songSignature(song: Song): String = songSignature(song.title, song.artists.map { it.name })

fun createTastePreferenceFromMode(mode: String): TastePreferenceConfig = when (mode) {
    TASTE_MODE_HYBRID -> TastePreferenceConfig(
        includeLocalLiked = true,
        dedupLocalLiked = true,
        includePlatformLiked = true,
        dedupPlatformLiked = true,
        useListeningStats = true,
        localPlaylistSeedMode = "all",
        localPlaylistDedupMode = "all",
        platformPlaylistSeedMode = "all",
        platformPlaylistDedupMode = "all",
        recallPlatformMode = "all"
    )
    TASTE_MODE_PLATFORM -> TastePreferenceConfig(
        includeLocalLiked = false,
        dedupLocalLiked = true,
        includePlatformLiked = true,
        dedupPlatformLiked = true,
        useListeningStats = true,
        localPlaylistSeedMode = "none",
        localPlaylistDedupMode = "all",
        platformPlaylistSeedMode = "all",
        platformPlaylistDedupMode = "all",
        recallPlatformMode = "all"
    )
    else -> TastePreferenceConfig(
        includeLocalLiked = true,
        dedupLocalLiked = true,
        includePlatformLiked = false,
        dedupPlatformLiked = false,
        useListeningStats = true,
        localPlaylistSeedMode = "all",
        localPlaylistDedupMode = "all",
        platformPlaylistSeedMode = "none",
        platformPlaylistDedupMode = "none",
        recallPlatformMode = "all"
    )
}

fun inferTastePresetMode(cfg: TastePreferenceConfig): String {
    val hasLocal = cfg.includeLocalLiked || cfg.localPlaylistSeedMode != "none"
    val hasPlatform = cfg.includePlatformLiked || cfg.platformPlaylistSeedMode != "none"
    return when {
        hasLocal && hasPlatform -> TASTE_MODE_HYBRID
        hasPlatform -> TASTE_MODE_PLATFORM
        else -> TASTE_MODE_LOCAL
    }
}

fun formatTasteModeLabel(mode: String): String = when (mode) {
    TASTE_MODE_HYBRID -> "本地 + 平台"
    TASTE_MODE_PLATFORM -> "仅平台"
    else -> "仅本地"
}

fun isItemSelected(mode: String, selectedIds: List<String>, id: String): Boolean = when (mode) {
    "all" -> true
    "none" -> false
    else -> id in selectedIds
}

fun toggleItemSelection(
    mode: String,
    selectedIds: List<String>,
    allIds: List<String>,
    id: String
): Pair<String, List<String>> {
    val current = when (mode) {
        "all" -> allIds.toMutableSet()
        "none" -> mutableSetOf()
        else -> selectedIds.toMutableSet()
    }
    if (!current.add(id)) current.remove(id)
    return when {
        current.isEmpty() -> "none" to emptyList()
        allIds.isNotEmpty() && current.size >= allIds.size -> "all" to emptyList()
        else -> "selected" to current.toList()
    }
}

fun formatTasteSummary(
    cfg: TastePreferenceConfig,
    allLocalIds: List<String>,
    allPlatformKeys: List<String>,
    allRecallIds: List<String>
): String {
    val seeds = mutableListOf<String>()
    if (cfg.includeLocalLiked) seeds.add("本地红心")
    if (cfg.includePlatformLiked) seeds.add("平台红心")
    val localSeedCount = when (cfg.localPlaylistSeedMode) {
        "all" -> allLocalIds.size
        "none" -> 0
        else -> cfg.selectedLocalSeedPlaylistIds.count { it in allLocalIds }
    }
    if (localSeedCount > 0) seeds.add("本地歌单 $localSeedCount")
    val platSeedCount = when (cfg.platformPlaylistSeedMode) {
        "all" -> allPlatformKeys.size
        "none" -> 0
        else -> cfg.selectedPlatformSeedPlaylistKeys.count { it in allPlatformKeys }
    }
    if (platSeedCount > 0) seeds.add("平台歌单 $platSeedCount")
    if (cfg.useListeningStats) seeds.add("常听统计")

    val recallCount = when (cfg.recallPlatformMode) {
        "all" -> allRecallIds.size
        "none" -> 0
        else -> cfg.selectedRecallPlatformIds.count { it in allRecallIds }
    }
    val seedText = if (seeds.isEmpty()) "默认热门" else seeds.joinToString(" · ")
    return "参考：$seedText · 召回 $recallCount/${allRecallIds.size} 平台"
}

fun isSongOwnedOrDisliked(
    song: Song,
    ownedKeys: Set<String>,
    ownedSignatures: Set<String>,
    dislikedEntries: List<DislikedSongEntry>
): Boolean {
    if (song.stableKey in ownedKeys) return true
    val sig = songSignature(song)
    if (sig.isNotEmpty() && sig in ownedSignatures) return true
    return dislikedEntries.any { it.key == song.stableKey || (sig.isNotEmpty() && it.signature == sig) }
}
