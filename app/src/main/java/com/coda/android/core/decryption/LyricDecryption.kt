package com.coda.android.core.decryption

import com.coda.android.core.crypto.HostCrypto
import kotlin.math.abs

data class LrcxWordTiming(val start: Int, val duration: Int)

data class LrcxParsedResult(
    val lrc: String,
    val translation: String? = null,
    val yrc: String? = null,
    val noLyric: Boolean = false
)

/**
 * KRC（酷狗）、QRC（QQ 音乐魔改 3DES）与 LRCX（酷我/波点）歌词解密。
 */
object LyricDecryption {
    private val KRC_MAGIC = byteArrayOf(0x6B, 0x72, 0x63, 0x31)
    private val KRC_KEY = byteArrayOf(
        0x40, 0x47, 0x61, 0x77, 0x5E, 0x32, 0x74, 0x47,
        0x51, 0x36, 0x31, 0x2D, 0xCE.toByte(), 0xD2.toByte(), 0x6E, 0x69
    )

    private val ROTATIONS = intArrayOf(1, 1, 2, 2, 2, 2, 2, 2, 1, 2, 2, 2, 2, 2, 2, 1)
    private val IP = intArrayOf(
        58, 50, 42, 34, 26, 18, 10, 2, 60, 52, 44, 36, 28, 20, 12, 4,
        62, 54, 46, 38, 30, 22, 14, 6, 64, 56, 48, 40, 32, 24, 16, 8,
        57, 49, 41, 33, 25, 17, 9, 1, 59, 51, 43, 35, 27, 19, 11, 3,
        61, 53, 45, 37, 29, 21, 13, 5, 63, 55, 47, 39, 31, 23, 15, 7
    )
    private val FP = intArrayOf(
        40, 8, 48, 16, 56, 24, 64, 32, 39, 7, 47, 15, 55, 23, 63, 31,
        38, 6, 46, 14, 54, 22, 62, 30, 37, 5, 45, 13, 53, 21, 61, 29,
        36, 4, 44, 12, 52, 20, 60, 28, 35, 3, 43, 11, 51, 19, 59, 27,
        34, 2, 42, 10, 50, 18, 58, 26, 33, 1, 41, 9, 49, 17, 57, 25
    )
    private val PC1 = intArrayOf(
        57, 49, 41, 33, 25, 17, 9, 1, 58, 50, 42, 34, 26, 18,
        10, 2, 59, 51, 43, 35, 27, 19, 11, 3, 60, 52, 44, 36,
        63, 55, 47, 39, 31, 23, 15, 7, 62, 54, 46, 38, 30, 22,
        14, 6, 61, 53, 45, 37, 29, 21, 13, 5, 28, 20, 12, 4
    )
    private val PC2 = intArrayOf(
        14, 17, 11, 24, 1, 5, 3, 28, 15, 6, 21, 10,
        23, 19, 12, 4, 26, 8, 16, 7, 27, 20, 13, 2,
        41, 52, 31, 37, 47, 55, 30, 40, 51, 45, 33, 48,
        44, 49, 39, 56, 34, 53, 46, 42, 50, 36, 29, 32
    )
    private val E = intArrayOf(
        32, 1, 2, 3, 4, 5, 4, 5, 6, 7, 8, 9,
        8, 9, 10, 11, 12, 13, 12, 13, 14, 15, 16, 17,
        16, 17, 18, 19, 20, 21, 20, 21, 22, 23, 24, 25,
        24, 25, 26, 27, 28, 29, 28, 29, 30, 31, 32, 1
    )
    private val P = intArrayOf(
        16, 7, 20, 21, 29, 12, 28, 17, 1, 15, 23, 26, 5, 18, 31, 10,
        2, 8, 24, 14, 32, 27, 3, 9, 19, 13, 30, 6, 22, 11, 4, 25
    )
    private val S = arrayOf(
        intArrayOf(14,4,13,1,2,15,11,8,3,10,6,12,5,9,0,7,0,15,7,4,14,2,13,1,10,6,12,11,9,5,3,8,4,1,14,8,13,6,2,11,15,12,9,7,3,10,5,0,15,12,8,2,4,9,1,7,5,11,3,14,10,0,6,13),
        intArrayOf(15,1,8,14,6,11,3,4,9,7,2,13,12,0,5,10,3,13,4,7,15,2,8,15,12,0,1,10,6,9,11,5,0,14,7,11,10,4,13,1,5,8,12,6,9,3,2,15,13,8,10,1,3,15,4,2,11,6,7,12,0,5,14,9),
        intArrayOf(10,0,9,14,6,3,15,5,1,13,12,7,11,4,2,8,13,7,0,9,3,4,6,10,2,8,5,14,12,11,15,1,13,6,4,9,8,15,3,0,11,1,2,12,5,10,14,7,1,10,13,0,6,9,8,7,4,15,14,3,11,5,2,12),
        intArrayOf(7,13,14,3,0,6,9,10,1,2,8,5,11,12,4,15,13,8,11,5,6,15,0,3,4,7,2,12,1,10,14,9,10,6,9,0,12,11,7,13,15,1,3,14,5,2,8,4,3,15,0,6,10,10,13,8,9,4,5,11,12,7,2,14),
        intArrayOf(2,12,4,1,7,10,11,6,8,5,3,15,13,0,14,9,14,11,2,12,4,7,13,1,5,0,15,10,3,9,8,6,4,2,1,11,10,13,7,8,15,9,12,5,6,3,0,14,11,8,12,7,1,14,2,13,6,15,0,9,10,4,5,3),
        intArrayOf(12,1,10,15,9,2,6,8,0,13,3,4,14,7,5,11,10,15,4,2,7,12,9,5,6,1,13,14,0,11,3,8,9,14,15,5,2,8,12,3,7,0,4,10,1,13,11,6,4,3,2,12,9,5,15,10,11,14,1,7,6,0,8,13),
        intArrayOf(4,11,2,14,15,0,8,13,3,12,9,7,5,10,6,1,13,0,11,7,4,9,1,10,14,3,5,12,2,15,8,6,1,4,11,13,12,3,7,14,10,15,6,8,0,5,9,2,6,11,13,8,1,4,10,7,9,5,0,15,14,2,3,12),
        intArrayOf(13,2,8,4,6,15,11,1,10,9,3,14,5,0,12,7,1,15,13,8,10,3,7,4,12,5,6,11,0,14,9,2,7,11,4,1,9,12,14,2,0,6,10,13,15,3,5,8,2,1,14,7,4,10,8,13,15,12,9,0,3,5,6,11)
    )

    private val decryptSchedules: Array<LongArray> by lazy {
        arrayOf(
            makeRoundKeys(bytesToLong(wordReversed("!@#)(NHL".toByteArray(Charsets.US_ASCII)))).reversedArray(),
            makeRoundKeys(bytesToLong(wordReversed("123ZXC!@".toByteArray(Charsets.US_ASCII)))),
            makeRoundKeys(bytesToLong(wordReversed("!@#)(*$%".toByteArray(Charsets.US_ASCII)))).reversedArray()
        )
    }

    private fun permuteBits(value: Long, inputWidth: Int, table: IntArray): Long {
        var result = 0L
        for (idx in table) {
            result = (result shl 1) or ((value ushr (inputWidth - idx)) and 1L)
        }
        return result
    }

    private fun rotate28(v: Int, amount: Int): Int =
        ((v shl amount) or (v ushr (28 - amount))) and 0x0FFFFFFF

    private fun compressedKey(left: Int, right: Int): Long {
        var result = 0L
        for (i in PC2.indices) {
            result = result shl 1
            val element = PC2[i]
            if (i < 24) {
                result = result or (((left ushr (28 - element)) and 1).toLong())
            } else {
                val position = element - 27
                if (position <= 28) {
                    result = result or (((right ushr (28 - position)) and 1).toLong())
                }
            }
        }
        return result
    }

    private fun makeRoundKeys(key: Long): LongArray {
        val selected = permuteBits(key, 64, PC1)
        var left = ((selected ushr 28) and 0x0FFFFFFFL).toInt()
        var right = (selected and 0x0FFFFFFFL).toInt()
        return LongArray(ROTATIONS.size) { i ->
            val rot = ROTATIONS[i]
            left = rotate28(left, rot)
            right = rotate28(right, rot)
            compressedKey(left, right)
        }
    }

    private fun wordReversed(bytes: ByteArray): ByteArray {
        val out = ByteArray(bytes.size)
        var offset = 0
        while (offset < bytes.size) {
            val end = minOf(offset + 4, bytes.size)
            for (i in 0 until (end - offset)) {
                out[offset + i] = bytes[end - 1 - i]
            }
            offset += 4
        }
        return out
    }

    private fun bytesToLong(bytes: ByteArray): Long {
        var res = 0L
        for (i in 0 until 8) {
            res = (res shl 8) or (bytes[i].toLong() and 0xFFL)
        }
        return res
    }

    private fun longToBytes(v: Long): ByteArray = ByteArray(8) { i ->
        ((v ushr ((7 - i) * 8)) and 0xFFL).toByte()
    }

    private fun feistel(value: Int, roundKey: Long): Int {
        val expanded = permuteBits(value.toLong() and 0xFFFFFFFFL, 32, E) xor roundKey
        var substituted = 0
        for (box in 0 until 8) {
            val six = ((expanded ushr (42 - box * 6)) and 0x3FL).toInt()
            val row = ((six and 0x20) ushr 4) or (six and 1)
            val col = (six ushr 1) and 0x0F
            substituted = (substituted shl 4) or S[box][row * 16 + col]
        }
        return permuteBits(substituted.toLong() and 0xFFFFFFFFL, 32, P).toInt()
    }

    private fun cryptBlock(input: Long, keys: LongArray): Long {
        val initial = permuteBits(input, 64, IP)
        var left = (initial ushr 32).toInt()
        var right = initial.toInt()
        for (k in keys) {
            val prev = right
            right = left xor feistel(right, k)
            left = prev
        }
        val swapped = ((right.toLong() and 0xFFFFFFFFL) shl 32) or (left.toLong() and 0xFFFFFFFFL)
        return permuteBits(swapped, 64, FP)
    }

    fun decryptKrc(base64Payload: String, inflateFn: (ByteArray) -> ByteArray): String? {
        return try {
            val data = HostCrypto.decodeBase64(base64Payload)
            if (data.size < 4 ||
                data[0] != KRC_MAGIC[0] || data[1] != KRC_MAGIC[1] ||
                data[2] != KRC_MAGIC[2] || data[3] != KRC_MAGIC[3]
            ) return null
            val compressed = ByteArray(data.size - 4) { i ->
                ((data[i + 4].toInt() and 0xFF) xor (KRC_KEY[i % KRC_KEY.size].toInt() and 0xFF)).toByte()
            }
            String(inflateFn(compressed), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun decryptQrc(hexPayload: String, inflateFn: (ByteArray) -> ByteArray): String? {
        if (hexPayload.isBlank()) return null
        return try {
            val encrypted = HostCrypto.decodeHex(hexPayload)
            if (encrypted.isEmpty() || encrypted.size % 8 != 0) return null
            val decrypted = ByteArray(encrypted.size)
            var offset = 0
            while (offset < encrypted.size) {
                val block = wordReversed(encrypted.copyOfRange(offset, offset + 8))
                var v = bytesToLong(block)
                v = cryptBlock(v, decryptSchedules[0])
                v = cryptBlock(v, decryptSchedules[1])
                v = cryptBlock(v, decryptSchedules[2])
                val outBlock = wordReversed(longToBytes(v))
                System.arraycopy(outBlock, 0, decrypted, offset, 8)
                offset += 8
            }
            val source = String(inflateFn(decrypted), Charsets.UTF_8)
            val content = extractQrcContent(source, "1") ?: extractQrcContent(source, "0")
            when {
                content != null -> decodeXmlEntities(content)
                source.startsWith("[") -> source
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractQrcContent(source: String, type: String): String? {
        val regex = Regex("""<Lyric_1\s+LyricType="$type"\s+LyricContent="([\s\S]*?)"\s*/>""")
        return regex.find(source)?.groupValues?.getOrNull(1)
    }

    private fun decodeXmlEntities(src: String): String = src
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&amp;", "&")

    fun extractLrcxFactors(content: String): Int {
        val m = Regex("""\[kuwo:([0-7]+)]""").find(content) ?: return 11
        return m.groupValues[1].toIntOrNull(8) ?: 11
    }

    fun decodeLrcxWordTiming(a: Int, b: Int, factors: Int): LrcxWordTiming? {
        val sf = factors / 10
        val df = factors % 10
        if (sf == 0 || df == 0) return null
        return LrcxWordTiming(
            start = abs((a + b) / (2 * sf)),
            duration = abs((a - b) / (2 * df))
        )
    }

    fun parseLrcx(content: String): LrcxParsedResult {
        val factors = extractLrcxFactors(content)
        val lrcLines = mutableListOf<String>()
        val transLines = mutableListOf<String>()
        val yrcLines = mutableListOf<String>()
        val seenTimes = mutableSetOf<Long>()
        val headRegex = Regex("""^\[(\d+):(\d+(?:\.\d+)?)]""")
        val wordRegex = Regex("""<(-?\d+),(-?\d+)>([^<]*)""")

        for (raw in content.lines()) {
            val line = raw.trim()
            val head = headRegex.find(line) ?: continue
            val min = head.groupValues[1].toLongOrNull() ?: continue
            val sec = head.groupValues[2].toDoubleOrNull() ?: continue
            val startMs = min * 60_000L + Math.round(sec * 1000.0)
            val stamp = head.value
            val body = line.substring(stamp.length)
            val matches = wordRegex.findAll(body).toList()
            if (matches.isEmpty()) {
                if (startMs in seenTimes) {
                    transLines.add("$stamp$body")
                } else {
                    seenTimes.add(startMs)
                    lrcLines.add("$stamp$body")
                }
            } else {
                val plain = StringBuilder()
                val yrcParts = StringBuilder()
                var maxEnd = 0
                for (wm in matches) {
                    val a = wm.groupValues[1].toIntOrNull() ?: 0
                    val b = wm.groupValues[2].toIntOrNull() ?: 0
                    val txt = wm.groupValues[3]
                    plain.append(txt)
                    val timing = decodeLrcxWordTiming(a, b, factors)
                    if (timing != null) {
                        yrcParts.append("(${startMs + timing.start},${timing.duration},0)").append(txt)
                        maxEnd = maxOf(maxEnd, timing.start + timing.duration)
                    }
                }
                seenTimes.add(startMs)
                lrcLines.add("$stamp$plain")
                if (yrcParts.isNotEmpty()) {
                    yrcLines.add("[$startMs,$maxEnd]$yrcParts")
                }
            }
        }
        return LrcxParsedResult(
            lrc = lrcLines.joinToString("\n"),
            translation = transLines.takeIf { it.isNotEmpty() }?.joinToString("\n"),
            yrc = yrcLines.takeIf { it.isNotEmpty() }?.joinToString("\n"),
            noLyric = lrcLines.isEmpty()
        )
    }
}
