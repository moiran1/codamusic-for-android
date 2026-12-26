package com.coda.android.core.player

import kotlin.math.abs
import kotlin.math.max

data class SourceHealthStats(
    var successCount: Int = 0,
    var failureCount: Int = 0,
    var consecutiveFailures: Int = 0,
    var avgLatencyMs: Double = 0.0,
    var cooldownUntilMs: Long = 0L
)

/**
 * 跨端统一的音源健康度追踪、短期熔断与单曲失败记忆（纯 Kotlin，线程安全）。
 * - 连续失败 >= 2 次进入 3 分钟冷却降权；
 * - 成功一次即清零连续失败并以 EMA 平滑更新平均响应耗时；
 * - 单曲维度失败记忆 TTL 为 10 分钟，避免重复请求无版权/无匹配源。
 */
class SourceHealthTracker {
    companion object {
        const val MAX_CONSECUTIVE_FAILURES = 2
        const val COOLDOWN_DURATION_MS = 3L * 60L * 1000L
        const val TRACK_FAILURE_TTL_MS = 10L * 60L * 1000L
        const val MAX_TRACK_FAILURE_ENTRIES = 500
    }

    private val lock = Any()
    private val stats = HashMap<String, SourceHealthStats>()
    private val trackFailures = HashMap<String, Long>()

    fun recordSuccess(sourceKey: String, latencyMs: Long, nowMs: Long = System.currentTimeMillis()) {
        if (sourceKey.isEmpty()) return
        val safeLatency = max(1L, latencyMs).toDouble()
        synchronized(lock) {
            val entry = stats.getOrPut(sourceKey) { SourceHealthStats() }
            entry.successCount += 1
            entry.consecutiveFailures = 0
            entry.cooldownUntilMs = 0L
            entry.avgLatencyMs = if (entry.avgLatencyMs <= 0.0) {
                safeLatency
            } else {
                entry.avgLatencyMs * 0.65 + safeLatency * 0.35
            }
        }
    }

    fun recordFailure(sourceKey: String, nowMs: Long = System.currentTimeMillis()) {
        if (sourceKey.isEmpty()) return
        synchronized(lock) {
            val entry = stats.getOrPut(sourceKey) { SourceHealthStats() }
            entry.failureCount += 1
            entry.consecutiveFailures += 1
            if (entry.consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
                entry.cooldownUntilMs = nowMs + COOLDOWN_DURATION_MS
            }
        }
    }

    fun isInCooldown(sourceKey: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        synchronized(lock) {
            val entry = stats[sourceKey] ?: return false
            nowMs < entry.cooldownUntilMs
        }

    fun getStats(sourceKey: String): SourceHealthStats? =
        synchronized(lock) { stats[sourceKey]?.copy() }

    fun recordTrackFailure(songKey: String, sourceKey: String, nowMs: Long = System.currentTimeMillis()) {
        if (songKey.isEmpty() || sourceKey.isEmpty()) return
        val key = "$songKey|$sourceKey"
        synchronized(lock) {
            trackFailures[key] = nowMs + TRACK_FAILURE_TTL_MS
            if (trackFailures.size > MAX_TRACK_FAILURE_ENTRIES) {
                val expired = trackFailures.filterValues { it <= nowMs }.keys.toList()
                for (k in expired) trackFailures.remove(k)
                if (trackFailures.size > MAX_TRACK_FAILURE_ENTRIES) {
                    val toDrop = trackFailures.entries
                        .sortedBy { it.value }
                        .take(trackFailures.size - MAX_TRACK_FAILURE_ENTRIES)
                        .map { it.key }
                    for (k in toDrop) trackFailures.remove(k)
                }
            }
        }
    }

    fun hasRecentTrackFailure(songKey: String, sourceKey: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val key = "$songKey|$sourceKey"
        synchronized(lock) {
            val exp = trackFailures[key] ?: return false
            if (nowMs >= exp) {
                trackFailures.remove(key)
                return false
            }
            return true
        }
    }

    fun rankSources(keys: List<String>, nowMs: Long = System.currentTimeMillis()): List<String> {
        if (keys.size <= 1) return keys
        val snapshot = synchronized(lock) {
            stats.mapValues { it.value.copy() }
        }
        return keys.withIndex().sortedWith { a, b ->
            val lStat = snapshot[a.value]
            val rStat = snapshot[b.value]
            val lCool = (lStat?.cooldownUntilMs ?: 0L) > nowMs
            val rCool = (rStat?.cooldownUntilMs ?: 0L) > nowMs
            if (lCool != rCool) return@sortedWith if (lCool) 1 else -1

            val lScore = healthScore(lStat)
            val rScore = healthScore(rStat)
            if (abs(lScore - rScore) > 0.05) return@sortedWith rScore.compareTo(lScore)

            val lLat = if ((lStat?.avgLatencyMs ?: 0.0) > 0.0) lStat!!.avgLatencyMs else 1500.0
            val rLat = if ((rStat?.avgLatencyMs ?: 0.0) > 0.0) rStat!!.avgLatencyMs else 1500.0
            if (abs(lLat - rLat) > 120.0) return@sortedWith lLat.compareTo(rLat)

            a.index.compareTo(b.index)
        }.map { it.value }
    }

    fun reset() {
        synchronized(lock) {
            stats.clear()
            trackFailures.clear()
        }
    }

    private fun healthScore(stat: SourceHealthStats?): Double {
        stat ?: return 0.7
        val total = stat.successCount + stat.failureCount
        if (total <= 0) return 0.7
        val rate = (stat.successCount + 1.0) / (total + 2.0)
        return max(0.05, rate - stat.consecutiveFailures * 0.15)
    }
}
