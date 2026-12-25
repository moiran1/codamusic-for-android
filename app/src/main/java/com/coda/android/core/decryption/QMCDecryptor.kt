package com.coda.android.core.decryption

import com.coda.android.core.crypto.HostCrypto
import kotlin.math.abs
import kotlin.math.tan

object QMCDecryptor {
    private val V2_PREFIX = "QQMusic EncV2,Key:".toByteArray(Charsets.UTF_8)
    private val MIX_KEY_1 = byteArrayOf(
        0x33, 0x38, 0x36, 0x5A, 0x4A, 0x59, 0x21, 0x40,
        0x23, 0x2A, 0x24, 0x25, 0x5E, 0x26, 0x29, 0x28
    )
    private val MIX_KEY_2 = byteArrayOf(
        0x2A, 0x2A, 0x23, 0x21, 0x28, 0x23, 0x24, 0x25,
        0x26, 0x5E, 0x61, 0x31, 0x63, 0x5A, 0x2C, 0x54
    )
    private const val FIRST_SEGMENT = 128
    private const val SEGMENT_SIZE = 5120

    fun simpleKey(): ByteArray = ByteArray(8) { i ->
        ((abs(tan(106.0 + i * 0.1)) * 100.0).toInt() and 0xFF).toByte()
    }

    private fun readUInt32BE(b: ByteArray, offset: Int): Long {
        return ((b[offset].toLong() and 0xFF) shl 24) or
            ((b[offset + 1].toLong() and 0xFF) shl 16) or
            ((b[offset + 2].toLong() and 0xFF) shl 8) or
            (b[offset + 3].toLong() and 0xFF)
    }

    private fun teaBlockDecrypt(block: ByteArray, k: LongArray): ByteArray {
        var v0 = readUInt32BE(block, 0)
        var v1 = readUInt32BE(block, 4)
        val delta = 0x9E3779B9L
        var sum = (delta * 16L) and 0xFFFFFFFFL
        for (i in 0 until 16) {
            val t1 = (((v0 shl 4) and 0xFFFFFFFFL) + k[2] xor ((v0 + sum) and 0xFFFFFFFFL) xor (((v0 ushr 5) + k[3]) and 0xFFFFFFFFL)) and 0xFFFFFFFFL
            v1 = (v1 - t1) and 0xFFFFFFFFL
            val t0 = (((v1 shl 4) and 0xFFFFFFFFL) + k[0] xor ((v1 + sum) and 0xFFFFFFFFL) xor (((v1 ushr 5) + k[1]) and 0xFFFFFFFFL)) and 0xFFFFFFFFL
            v0 = (v0 - t0) and 0xFFFFFFFFL
            sum = (sum - delta) and 0xFFFFFFFFL
        }
        return byteArrayOf(
            ((v0 ushr 24) and 0xFF).toByte(),
            ((v0 ushr 16) and 0xFF).toByte(),
            ((v0 ushr 8) and 0xFF).toByte(),
            (v0 and 0xFF).toByte(),
            ((v1 ushr 24) and 0xFF).toByte(),
            ((v1 ushr 16) and 0xFF).toByte(),
            ((v1 ushr 8) and 0xFF).toByte(),
            (v1 and 0xFF).toByte()
        )
    }

    fun teaDecrypt(input: ByteArray, key: ByteArray): ByteArray {
        require(input.size % 8 == 0 && input.size >= 16 && key.size == 16) { "加密文件的密钥无效" }
        val k = LongArray(4) { i -> readUInt32BE(key, i * 4) }
        var dest = teaBlockDecrypt(input.copyOfRange(0, 8), k)
        val padding = dest[0].toInt() and 0x7
        val outputCount = input.size - 1 - padding - 2 - 7
        require(outputCount >= 0) { "加密文件的密钥无效" }
        val output = ByteArray(outputCount)
        var outIdx = 0
        var previous = ByteArray(8)
        var current = input.copyOfRange(0, 8)
        var position = 8
        var index = 1 + padding

        fun advanceBlock() {
            require(position + 8 <= input.size) { "加密文件的密钥无效" }
            previous = current
            current = input.copyOfRange(position, position + 8)
            val xored = ByteArray(8) { i -> (dest[i].toInt() xor current[i].toInt()).toByte() }
            dest = teaBlockDecrypt(xored, k)
            position += 8
            index = 0
        }

        var salt = 1
        while (salt <= 2) {
            if (index < 8) {
                index++
                salt++
            } else {
                advanceBlock()
            }
        }
        while (outIdx < outputCount) {
            if (index < 8) {
                output[outIdx++] = (dest[index].toInt() xor previous[index].toInt()).toByte()
                index++
            } else {
                advanceBlock()
            }
        }
        return output
    }

    fun deriveKey(ekey: String): ByteArray {
        val trimmed = ekey.trim { it <= ' ' }
        var raw = HostCrypto.decodeBase64(trimmed)
        if (raw.size >= V2_PREFIX.size && raw.copyOfRange(0, V2_PREFIX.size).contentEquals(V2_PREFIX)) {
            var inner = raw.copyOfRange(V2_PREFIX.size, raw.size)
            inner = teaDecrypt(inner, MIX_KEY_1)
            inner = teaDecrypt(inner, MIX_KEY_2)
            raw = HostCrypto.decodeBase64(String(inner, Charsets.UTF_8))
        }
        require(raw.size >= 16) { "加密文件的密钥无效" }
        val simple = simpleKey()
        val teaKey = ByteArray(16)
        for (i in 0 until 8) {
            teaKey[i shl 1] = simple[i]
            teaKey[(i shl 1) + 1] = raw[i]
        }
        val tail = teaDecrypt(raw.copyOfRange(8, raw.size), teaKey)
        return raw.copyOfRange(0, 8) + tail
    }

    fun decrypt(data: ByteArray, ekey: String): ByteArray {
        val key = deriveKey(ekey)
        val out = data.copyOf()
        if (key.size > 300) {
            rc4Decrypt(out, key)
        } else {
            mapDecrypt(out, key)
        }
        return out
    }

    private fun mapDecrypt(bytes: ByteArray, key: ByteArray) {
        val n = key.size
        for (i in bytes.indices) {
            var position = i
            if (position > 0x7FFF) position %= 0x7FFF
            val index = ((position.toLong() * position.toLong() + 71214L) % n).toInt()
            val value = key[index].toInt() and 0xFF
            val rotate = ((index and 0x7) + 4) % 8
            val rotated = (((value shl rotate) and 0xFF) or (value ushr rotate)) and 0xFF
            bytes[i] = ((bytes[i].toInt() and 0xFF) xor rotated).toByte()
        }
    }

    private fun rc4Decrypt(bytes: ByteArray, key: ByteArray) {
        val n = key.size
        val box = ByteArray(n) { (it and 0xFF).toByte() }
        var j = 0
        for (i in 0 until n) {
            j = (j + (box[i].toInt() and 0xFF) + (key[i % n].toInt() and 0xFF)) % n
            val tmp = box[i]
            box[i] = box[j]
            box[j] = tmp
        }
        var hash = 1L
        for (i in 0 until n) {
            val v = (key[i].toInt() and 0xFF).toLong()
            if (v == 0L) continue
            val next = (hash * v) and 0xFFFFFFFFL
            if (next == 0L || next <= hash) break
            hash = next
        }

        fun segmentKey(id: Int): Int {
            val seed = key[id % n].toInt() and 0xFF
            if (seed == 0) return 0
            val idx = ((hash.toDouble() / ((id + 1).toDouble() * seed.toDouble())) * 100.0).toLong()
            return (idx % n).toInt()
        }

        var offset = 0
        var remaining = bytes.size
        if (offset < FIRST_SEGMENT) {
            val count = minOf(remaining, FIRST_SEGMENT - offset)
            for (i in 0 until count) {
                bytes[offset + i] = ((bytes[offset + i].toInt() and 0xFF) xor (key[segmentKey(offset + i)].toInt() and 0xFF)).toByte()
            }
            offset += count
            remaining -= count
        }

        val scratch = ByteArray(n)
        while (remaining > 0) {
            val count = minOf(remaining, SEGMENT_SIZE - (offset % SEGMENT_SIZE))
            System.arraycopy(box, 0, scratch, 0, n)
            var sJ = 0
            var sK = 0
            val skip = (offset % SEGMENT_SIZE) + segmentKey(offset / SEGMENT_SIZE)
            for (i in -skip until count) {
                sJ++
                if (sJ == n) sJ = 0
                sK += scratch[sJ].toInt() and 0xFF
                if (sK >= n) sK %= n
                val tmp = scratch[sJ]
                scratch[sJ] = scratch[sK]
                scratch[sK] = tmp
                if (i >= 0) {
                    var sum = (scratch[sJ].toInt() and 0xFF) + (scratch[sK].toInt() and 0xFF)
                    if (sum >= n) sum %= n
                    bytes[offset + i] = ((bytes[offset + i].toInt() and 0xFF) xor (scratch[sum].toInt() and 0xFF)).toByte()
                }
            }
            offset += count
            remaining -= count
        }
    }
}
