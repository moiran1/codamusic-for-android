package com.coda.android.core.player

import com.coda.android.core.model.AudioQuality
import com.coda.android.core.model.Song
import kotlin.math.abs

enum class SwitchCandidateKind {
    PLATFORM_SONG,
    LX_SOURCE
}

data class SwitchCandidate(
    val key: String,
    val kind: SwitchCandidateKind,
    val sourceId: String,
    val sourceName: String,
    val song: Song,
    val badgeText: String,
    val qualityHint: String,
    val durationMs: Long,
    val score: Int,
    val isCurrentPlaying: Boolean,
    val readinessTier: Int = 2
)

fun shortQualityTag(quality: AudioQuality): String = when (quality) {
    AudioQuality.JYMASTER -> "母带"
    AudioQuality.HIRES -> "Hi-Res"
    AudioQuality.LOSSLESS -> "FLAC"
    AudioQuality.EXHIGH -> "320k"
    AudioQuality.HIGHER -> "192k"
    AudioQuality.STANDARD -> "128k"
}

private fun normalizeSwitchText(value: String): String =
    value.trim().lowercase().replace(Regex("\\s+"), " ")

private fun stripTitleSuffix(title: String): String {
    val norm = normalizeSwitchText(title)
    val stripped = norm
        .replace(Regex("\\([^)]*\\)"), "")
        .replace(Regex("（[^）]*）"), "")
        .replace(Regex("\\[[^\\]]*]"), "")
        .trim()
    return stripped.ifEmpty { norm }
}

/**
 * 1:1 对齐鸿蒙 `SourceSwitcher.ets`：计算候选音源就绪度层级
 * 3 = 当前播放, 2 = 已就绪(已登录/免登录/LX就绪), 1 = 未登录, 0 = 异常/失败不可用
 */
fun computeCandidateReadinessTier(
    kind: SwitchCandidateKind,
    isCurrentPlaying: Boolean,
    isFailed: Boolean,
    isActive: Boolean,
    hasAuth: Boolean,
    loggedIn: Boolean
): Int {
    if (isFailed) return 0
    if (isCurrentPlaying) return 3
    if (kind == SwitchCandidateKind.LX_SOURCE) return if (isActive) 2 else 0
    if (!isActive) return 0
    if (!hasAuth || loggedIn) return 2
    return 1
}

fun scoreCandidateMatch(reference: Song, candidate: Song): Int {
    var score = 0
    val refTitle = normalizeSwitchText(reference.title)
    val candTitle = normalizeSwitchText(candidate.title)
    val refStem = stripTitleSuffix(reference.title)
    val candStem = stripTitleSuffix(candidate.title)

    score += when {
        refTitle.isNotEmpty() && refTitle == candTitle -> 100
        (refStem.isNotEmpty() && refStem == candStem) ||
            (refTitle.isNotEmpty() && candTitle.contains(refTitle)) ||
            (candTitle.isNotEmpty() && refTitle.contains(candTitle)) -> 55
        else -> 10
    }

    var exactArtistHit = false
    var partialArtistHit = false
    for (r in reference.artists) {
        val rn = normalizeSwitchText(r.name)
        if (rn.isEmpty()) continue
        for (c in candidate.artists) {
            val cn = normalizeSwitchText(c.name)
            if (cn.isEmpty()) continue
            if (rn == cn) {
                exactArtistHit = true
                break
            }
            if (rn.contains(cn) || cn.contains(rn)) partialArtistHit = true
        }
        if (exactArtistHit) break
    }
    score += when {
        exactArtistHit -> 60
        partialArtistHit -> 30
        else -> 0
    }

    val refAlbum = normalizeSwitchText(reference.album?.name ?: "")
    val candAlbum = normalizeSwitchText(candidate.album?.name ?: "")
    if (refAlbum.isNotEmpty() && candAlbum.isNotEmpty() && refAlbum == candAlbum) {
        score += 15
    }

    val refDur = reference.durationMs
    val candDur = candidate.durationMs
    if (refDur > 0L && candDur > 0L) {
        val diff = abs(refDur - candDur)
        when {
            diff <= 3_000L -> score += 25
            diff <= 8_000L -> score += 12
            diff > 30_000L -> score -= 15
        }
    }

    if (candidate.id == reference.id && candidate.provider == reference.provider) {
        score += 10
    }
    if (AudioStreamValidator.isVersionMismatch(reference.title, candidate.title)) {
        score -= 25
    }
    return score
}

fun selectBestCrossPlatformMatch(reference: Song, candidates: List<Song>, minScore: Int = 85): Song? =
    candidates
        .map { it to scoreCandidateMatch(reference, it) }
        .filter { it.second >= minScore }
        .maxByOrNull { it.second }
        ?.first

fun shouldPreservePositionOnSwitch(reference: Song, candidate: Song): Boolean {
    val refStem = stripTitleSuffix(reference.title)
    val candStem = stripTitleSuffix(candidate.title)
    if (refStem.isEmpty() || candStem.isEmpty() || refStem != candStem) return false
    val refDur = reference.durationMs
    val candDur = candidate.durationMs
    if (refDur <= 0L || candDur <= 0L) return true
    return abs(refDur - candDur) <= 15_000L
}

fun buildSmartRecommendations(
    byPlatform: Map<String, List<SwitchCandidate>>,
    directCandidates: List<SwitchCandidate>,
    platformOrder: List<String>,
    maxPerPlatform: Int = 4,
    tierResolver: ((SwitchCandidate) -> Int)? = null
): List<SwitchCandidate> {
    val seen = mutableSetOf<String>()
    val combined = mutableListOf<SwitchCandidate>()
    val orderMap = platformOrder.withIndex().associate { it.value to it.index }
    val fallbackRank = platformOrder.size + 1000

    for (c in directCandidates) {
        if (seen.add(c.key)) combined.add(c)
    }
    for (items in byPlatform.values) {
        for (c in items.take(maxPerPlatform)) {
            if (seen.add(c.key)) combined.add(c)
        }
    }

    combined.sortWith { a, b ->
        val tierA = tierResolver?.invoke(a) ?: a.readinessTier
        val tierB = tierResolver?.invoke(b) ?: b.readinessTier
        if (tierB != tierA) return@sortWith tierB - tierA
        if (b.score != a.score) return@sortWith b.score - a.score
        val ra = orderMap[a.sourceId] ?: fallbackRank
        val rb = orderMap[b.sourceId] ?: fallbackRank
        ra - rb
    }
    return combined
}
