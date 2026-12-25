package com.coda.android.core.player

import kotlin.math.abs

const val LYRIC_SCROLL_LEAD_MS: Long = 80L
const val LYRIC_CLOCK_TICK_MS: Long = 33L
private const val MAX_EXTRAPOLATION_MS: Long = 1500L
private const val DRIFT_SNAP_MS: Long = 120L

data class LyricClockAnchor(
    val positionMs: Long = 0L,
    val wallClockMs: Long = 0L,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val playbackSpeed: Float = 1f,
    val durationMs: Long = 0L
)

object LyricClock {
    fun computeInterpolatedPositionMs(anchor: LyricClockAnchor, nowMs: Long): Long {
        val base = anchor.positionMs.coerceAtLeast(0L)
        if (!anchor.playing || anchor.buffering) {
            return if (anchor.durationMs > 0L) base.coerceAtMost(anchor.durationMs) else base
        }
        val speed = if (anchor.playbackSpeed > 0f) anchor.playbackSpeed else 1f
        val elapsed = (nowMs - anchor.wallClockMs).coerceIn(0L, MAX_EXTRAPOLATION_MS)
        val extrapolated = base + (elapsed * speed).toLong()
        return if (anchor.durationMs > 0L) extrapolated.coerceIn(0L, anchor.durationMs) else extrapolated
    }

    fun reconcile(
        current: LyricClockAnchor,
        reportedPosMs: Long,
        nowMs: Long,
        playing: Boolean,
        buffering: Boolean,
        playbackSpeed: Float,
        durationMs: Long
    ): LyricClockAnchor {
        val safeReported = if (durationMs > 0L) reportedPosMs.coerceIn(0L, durationMs) else reportedPosMs.coerceAtLeast(0L)
        val safeSpeed = if (playbackSpeed > 0f) playbackSpeed else 1f
        if (!playing || buffering || !current.playing || abs(safeSpeed - current.playbackSpeed) > 0.01f) {
            return LyricClockAnchor(safeReported, nowMs, playing, buffering, safeSpeed, durationMs)
        }
        val predicted = computeInterpolatedPositionMs(current, nowMs)
        val drift = safeReported - predicted
        val nextPos = if (abs(drift) >= DRIFT_SNAP_MS) safeReported
        else if (drift < 0L && abs(drift) <= 45L) predicted
        else safeReported
        return LyricClockAnchor(nextPos, nowMs, true, false, safeSpeed, durationMs)
    }
}
