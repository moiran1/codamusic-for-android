package com.coda.android.core.player

import com.coda.android.core.model.AudioQuality

data class StreamValidationResult(
    val isTrialOrIncomplete: Boolean,
    val reason: String
) {
    companion object {
        val OK = StreamValidationResult(false, "")
    }
}

/**
 * 统一音频流完整性校验与版本防误配规则（纯 Kotlin，零 Android SDK 依赖）。
 * 与 iOS Mune / HarmonyOS 版 100% 对齐。
 */
object AudioStreamValidator {
    private val trialUrlMarkers = listOf(
        "/trial/",
        "free_trial",
        "freetrial",
        "audition",
        "preview=1",
        "preview=true",
        "/preview/"
    )

    private val versionMismatchTokens = listOf(
        "dj",
        "remix",
        "伴奏",
        "instrumental",
        "karaoke",
        "ktv",
        "live",
        "现场",
        "翻唱",
        "cover",
        "片段",
        "铃声",
        "sped up",
        "0.8x",
        "降调",
        "变速"
    )

    fun evaluateMetadata(
        url: String,
        isTrialFlag: Boolean,
        durationMs: Long,
        bitrate: Int,
        sizeBytes: Long,
        expectedDurationMs: Long
    ): StreamValidationResult {
        if (isTrialFlag) {
            return StreamValidationResult(true, "服务端标记为试听片段")
        }
        val lowerUrl = url.lowercase()
        if (trialUrlMarkers.any { lowerUrl.contains(it) }) {
            return StreamValidationResult(true, "URL 命中试听片段特征")
        }
        val normalizedDurationMs = if (durationMs in 1L..999L && expectedDurationMs >= 30_000L) {
            durationMs * 1_000L
        } else {
            durationMs
        }
        if (normalizedDurationMs > 0L && expectedDurationMs >= 60_000L) {
            if (normalizedDurationMs < (expectedDurationMs * 0.65).toLong()) {
                return StreamValidationResult(true, "返回时长过短（${normalizedDurationMs / 1000}s/${expectedDurationMs / 1000}s）")
            }
            if (expectedDurationMs >= 75_000L && normalizedDurationMs <= 46_000L) {
                return StreamValidationResult(true, "返回时长疑似试听（${normalizedDurationMs / 1000}s）")
            }
        }
        val bitrateKbps = if (bitrate >= 10_000) bitrate / 1000 else bitrate
        if (bitrateKbps in 1 until 96) {
            return StreamValidationResult(true, "码率过低（${bitrateKbps}kbps）")
        }
        if (sizeBytes > 0L && expectedDurationMs >= 60_000L && sizeBytes < 450_000L) {
            return StreamValidationResult(true, "文件体积过小（${sizeBytes / 1024}KB）")
        }
        return StreamValidationResult.OK
    }

    fun evaluateActualDuration(actualDurationMs: Long, expectedDurationMs: Long): Boolean {
        if (expectedDurationMs < 75_000L || actualDurationMs <= 1_000L) return false
        return actualDurationMs <= 48_000L && actualDurationMs < (expectedDurationMs * 0.55).toLong()
    }

    fun isVersionMismatch(originalTitle: String, candidateTitle: String): Boolean {
        val orig = originalTitle.lowercase()
        val cand = candidateTitle.lowercase()
        if (orig.isEmpty() || cand.isEmpty()) return false
        for (token in versionMismatchTokens) {
            if (containsVersionToken(cand, token) && !containsVersionToken(orig, token)) {
                return true
            }
        }
        return false
    }

    private fun containsVersionToken(text: String, token: String): Boolean {
        val isAscii = token.all { it.code <= 127 }
        if (!isAscii) return text.contains(token)
        val regex = Regex("(?<![a-z0-9])${Regex.escape(token)}(?![a-z0-9])", RegexOption.IGNORE_CASE)
        return regex.containsMatchIn(text)
    }

    fun qualityFallbackChainForLx(desired: AudioQuality): List<String> = when (desired) {
        AudioQuality.JYMASTER, AudioQuality.HIRES -> listOf("hires", "flac24bit", "flac", "320k", "128k")
        AudioQuality.LOSSLESS -> listOf("flac", "320k", "128k")
        AudioQuality.EXHIGH -> listOf("320k", "192k", "128k")
        AudioQuality.HIGHER -> listOf("192k", "320k", "128k")
        AudioQuality.STANDARD -> listOf("128k", "320k")
    }
}
