package com.coda.android.core.player

import com.coda.android.core.crypto.HostCrypto
import com.coda.android.core.decryption.LyricDecryption
import com.coda.android.core.model.LyricWord
import com.coda.android.core.model.LyricsData
import com.coda.android.core.model.TimedLyricLine

object LyricParser {
    private val LRC_LINE_REGEX = Regex("""^((?:\[\d+:\d+(?:\.\d+)?])+)(.*)$""")
    private val LRC_STAMP_REGEX = Regex("""\[(\d+):(\d+(?:\.\d+)?)]""")
    private val YRC_LINE_REGEX = Regex("""^\[(\d+),(\d+)](.*)$""")
    private val YRC_WORD_REGEX = Regex("""\((\d+),(\d+),\d+\)([^(]*)""")
    private val QRC_WORD_REGEX = Regex("""([^(]*)\((\d+),(\d+)\)""")

    fun parseLyricsData(data: LyricsData): List<TimedLyricLine> {
        val baseLines: MutableList<TimedLyricLine> = when {
            data.yrc.isNotBlank() -> parseYrc(data.yrc).toMutableList()
            data.qrc.isNotBlank() -> {
                val rawQrc = if (data.qrc.trimStart().startsWith("[")) data.qrc
                else LyricDecryption.decryptQrc(data.qrc) { HostCrypto.inflate(it, "zlib") } ?: ""
                if (rawQrc.isNotBlank()) parseQrc(rawQrc).toMutableList() else mutableListOf()
            }
            data.krc.isNotBlank() -> {
                val rawKrc = if (data.krc.trimStart().startsWith("[")) data.krc
                else LyricDecryption.decryptKrc(data.krc) { HostCrypto.inflate(it, "zlib") } ?: ""
                if (rawKrc.isNotBlank()) parseLrc(rawKrc).toMutableList() else mutableListOf()
            }
            else -> mutableListOf()
        }

        if (baseLines.isEmpty() && data.lrc.isNotBlank()) {
            baseLines.addAll(parseLrc(data.lrc))
        }
        if (baseLines.isEmpty()) return emptyList()

        val sorted = baseLines.sortedBy { it.startMs }.toMutableList()
        for (i in sorted.indices) {
            if (sorted[i].endMs <= sorted[i].startMs) {
                val nextStart = sorted.getOrNull(i + 1)?.startMs ?: (sorted[i].startMs + 5000L)
                sorted[i] = sorted[i].copy(endMs = nextStart)
            }
        }
        normalizeLineEndings(sorted)

        if (data.tlyric.isNotBlank()) {
            val trans = parseLrc(data.tlyric)
            attachAuxiliary(sorted, trans) { line, txt -> line.copy(translation = txt) }
        }
        if (data.romalrc.isNotBlank()) {
            val roma = parseLrc(data.romalrc)
            attachAuxiliary(sorted, roma) { line, txt -> line.copy(romanization = txt) }
        }
        return sorted
    }

    private const val MAX_WORD_DURATION_MS = 6_000L
    private const val LONG_GAP_THRESHOLD_MS = 8_000L
    private const val MIN_ESTIMATED_LINE_MS = 2_500L
    private const val MAX_ESTIMATED_LINE_MS = 8_000L
    private const val MS_PER_CHAR_ESTIMATE = 320L

    private fun normalizeLineEndings(lines: MutableList<TimedLyricLine>) {
        for (i in lines.indices) {
            val line = lines[i]
            val nextStart = lines.getOrNull(i + 1)?.startMs
            if (line.words.isNotEmpty()) {
                var lastEnd = line.startMs
                val clampedWords = line.words.map { w ->
                    val dur = w.durationMs.coerceIn(0L, MAX_WORD_DURATION_MS)
                    val end = w.startMs + dur
                    if (end > lastEnd) lastEnd = end
                    if (dur == w.durationMs) w else w.copy(durationMs = dur)
                }
                val newEnd = if (lastEnd > line.startMs) {
                    if (nextStart != null) minOf(lastEnd, nextStart) else lastEnd
                } else {
                    line.endMs
                }
                lines[i] = line.copy(endMs = newEnd, words = clampedWords)
            } else {
                val gap = if (nextStart != null) nextStart - line.startMs else line.endMs - line.startMs
                if (gap > LONG_GAP_THRESHOLD_MS || (nextStart == null && (line.endMs <= line.startMs || gap > LONG_GAP_THRESHOLD_MS))) {
                    val est = (line.text.trim().length * MS_PER_CHAR_ESTIMATE)
                        .coerceIn(MIN_ESTIMATED_LINE_MS, MAX_ESTIMATED_LINE_MS)
                    val dur = if (nextStart != null) minOf(est, (nextStart - line.startMs).coerceAtLeast(0L)) else est
                    lines[i] = line.copy(endMs = line.startMs + dur)
                }
            }
        }
    }

    fun parseLrc(text: String): List<TimedLyricLine> {
        val out = mutableListOf<TimedLyricLine>()
        for (raw in text.lines()) {
            val line = raw.trim()
            val m = LRC_LINE_REGEX.find(line) ?: continue
            val content = m.groupValues[2].trim()
            if (content.isEmpty()) continue
            val stamps = LRC_STAMP_REGEX.findAll(m.groupValues[1])
            for (s in stamps) {
                val min = s.groupValues[1].toLongOrNull() ?: continue
                val sec = s.groupValues[2].toDoubleOrNull() ?: continue
                val ms = min * 60_000L + Math.round(sec * 1000.0)
                out.add(TimedLyricLine(startMs = ms, text = content))
            }
        }
        return out.sortedBy { it.startMs }
    }

    fun parseYrc(text: String): List<TimedLyricLine> {
        val out = mutableListOf<TimedLyricLine>()
        for (raw in text.lines()) {
            val line = raw.trim()
            val m = YRC_LINE_REGEX.find(line) ?: continue
            val start = m.groupValues[1].toLongOrNull() ?: continue
            val dur = m.groupValues[2].toLongOrNull() ?: 0L
            val body = m.groupValues[3]
            val words = mutableListOf<LyricWord>()
            val plain = StringBuilder()
            for (wm in YRC_WORD_REGEX.findAll(body)) {
                val ws = wm.groupValues[1].toLongOrNull() ?: start
                val wd = wm.groupValues[2].toLongOrNull() ?: 0L
                val wt = wm.groupValues[3]
                if (wt.isNotEmpty()) {
                    words.add(LyricWord(wt, ws, wd))
                    plain.append(wt)
                }
            }
            if (plain.isNotBlank()) {
                out.add(TimedLyricLine(start, start + dur, plain.toString().trim(), words = words))
            }
        }
        return out.sortedBy { it.startMs }
    }

    fun parseQrc(text: String): List<TimedLyricLine> {
        val out = mutableListOf<TimedLyricLine>()
        for (raw in text.lines()) {
            val line = raw.trim()
            val m = YRC_LINE_REGEX.find(line) ?: continue
            val start = m.groupValues[1].toLongOrNull() ?: continue
            val dur = m.groupValues[2].toLongOrNull() ?: 0L
            val body = m.groupValues[3]
            val words = mutableListOf<LyricWord>()
            val plain = StringBuilder()
            for (wm in QRC_WORD_REGEX.findAll(body)) {
                val wt = wm.groupValues[1]
                val ws = wm.groupValues[2].toLongOrNull() ?: start
                val wd = wm.groupValues[3].toLongOrNull() ?: 0L
                if (wt.isNotEmpty()) {
                    words.add(LyricWord(wt, ws, wd))
                    plain.append(wt)
                }
            }
            if (plain.isNotBlank()) {
                out.add(TimedLyricLine(start, start + dur, plain.toString().trim(), words = words))
            }
        }
        return out.sortedBy { it.startMs }
    }

    private fun attachAuxiliary(
        target: MutableList<TimedLyricLine>,
        aux: List<TimedLyricLine>,
        assign: (TimedLyricLine, String) -> TimedLyricLine
    ) {
        for (i in target.indices) {
            val line = target[i]
            val match = aux.minByOrNull { kotlin.math.abs(it.startMs - line.startMs) } ?: continue
            val clean = match.text.trim()
            if (clean.isEmpty() || clean == "//") continue
            if (kotlin.math.abs(match.startMs - line.startMs) <= 1200L) {
                target[i] = assign(line, clean)
            }
        }
    }

    fun findActiveLyricIndex(lines: List<TimedLyricLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        var lo = 0
        var hi = lines.lastIndex
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].startMs <= positionMs) {
                ans = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return ans
    }
}
