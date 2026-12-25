package com.coda.android.core.decryption

import com.coda.android.core.crypto.HostCrypto

/**
 * 汽水音乐 `play_auth`（`spade_a`）密钥派生与 MP4 AES-128-CTR 解密。
 */
object QishuiDecryptor {
    fun deriveKey(playAuth: String): ByteArray {
        val data = HostCrypto.decodeBase64(playAuth.trim())
        require(data.size >= 3) { "汽水音频解密失败" }
        val padding = ((data[0].toInt() and 0xFF) xor (data[1].toInt() and 0xFF) xor (data[2].toInt() and 0xFF)) - 48
        require(padding in 0..(data.size - 2)) { "汽水音频解密失败" }
        val encoded = data.copyOfRange(1, data.size - padding)
        require(encoded.isNotEmpty()) { "汽水音频解密失败" }
        val decoded = ByteArray(encoded.size)
        for (i in encoded.indices) {
            val prev = when (i) {
                0 -> 0xFA
                1 -> 0x55
                else -> encoded[i - 2].toInt() and 0xFF
            }
            var v = ((encoded[i].toInt() and 0xFF) xor prev) - Integer.bitCount(i) - 21
            if (v < 0) v += 255
            decoded[i] = (v and 0xFF).toByte()
        }
        val skipChar = (decoded[0].toInt() and 0xFF).toChar().toString()
        val skip = skipChar.toIntOrNull(36) ?: throw IllegalArgumentException("汽水音频解密失败")
        require(decoded.size >= 33 && decoded.size - skip == 33) { "汽水音频解密失败" }
        val hexStr = String(decoded.copyOfRange(1, 33), Charsets.US_ASCII)
        val key = HostCrypto.decodeHex(hexStr)
        require(key.size == 16) { "汽水音频解密失败" }
        return key
    }

    private data class Mp4Box(val type: String, val start: Int, val payloadStart: Int, val end: Int)

    private fun readU32(b: ByteArray, off: Int): Long =
        ((b[off].toLong() and 0xFF) shl 24) or
            ((b[off + 1].toLong() and 0xFF) shl 16) or
            ((b[off + 2].toLong() and 0xFF) shl 8) or
            (b[off + 3].toLong() and 0xFF)

    private fun parseBoxes(bytes: ByteArray, start: Int, end: Int): List<Mp4Box> {
        val out = mutableListOf<Mp4Box>()
        var cursor = start
        while (cursor < end) {
            val rem = end - cursor
            if (rem < 8 || out.size >= 8192) break
            var size = readU32(bytes, cursor)
            val headerLen = if (size == 1L) 16 else 8
            if (size == 1L && rem >= 16) {
                size = (readU32(bytes, cursor + 8) shl 32) or readU32(bytes, cursor + 12)
            } else if (size == 0L) {
                size = rem.toLong()
            }
            if (size < headerLen || size > rem) break
            val boxEnd = cursor + size.toInt()
            val type = String(bytes.copyOfRange(cursor + 4, cursor + 8), Charsets.US_ASCII)
            out.add(Mp4Box(type, cursor, cursor + headerLen, boxEnd))
            cursor = boxEnd
        }
        return out
    }

    fun decrypt(bytes: ByteArray, playAuth: String): ByteArray {
        val key = deriveKey(playAuth)
        val out = bytes.copyOf()
        val top = parseBoxes(out, 0, out.size)
        val mdat = top.firstOrNull { it.type == "mdat" } ?: return out
        val moov = top.firstOrNull { it.type == "moov" } ?: return out
        val moovKids = parseBoxes(out, moov.payloadStart, moov.end)
        val trak = moovKids.firstOrNull { it.type == "trak" } ?: return out
        val mdia = parseBoxes(out, trak.payloadStart, trak.end).firstOrNull { it.type == "mdia" } ?: return out
        val minf = parseBoxes(out, mdia.payloadStart, mdia.end).firstOrNull { it.type == "minf" } ?: return out
        val stbl = parseBoxes(out, minf.payloadStart, minf.end).firstOrNull { it.type == "stbl" } ?: return out
        val stblKids = parseBoxes(out, stbl.payloadStart, stbl.end)
        val senc = stblKids.firstOrNull { it.type == "senc" } ?: return out
        val stsz = stblKids.firstOrNull { it.type == "stsz" } ?: return out

        val sampleSizes = parseStsz(out, stsz)
        if (sampleSizes.isEmpty()) return out
        val ivs = parseSenc(out, senc, sampleSizes.size)

        var offset = mdat.payloadStart
        for (i in sampleSizes.indices) {
            val len = sampleSizes[i]
            if (offset + len > mdat.end) break
            val iv = ByteArray(16)
            val srcIv = ivs.getOrNull(i) ?: ByteArray(8)
            System.arraycopy(srcIv, 0, iv, 0, minOf(srcIv.size, 8))
            val enc = out.copyOfRange(offset, offset + len)
            val dec = HostCrypto.cipher("aes", "ctr", false, enc, key, iv, false)
            System.arraycopy(dec, 0, out, offset, dec.size)
            offset += len
        }
        return out
    }

    private fun parseStsz(bytes: ByteArray, box: Mp4Box): IntArray {
        val p = box.payloadStart
        if (p + 12 > box.end) return IntArray(0)
        val defaultSize = readU32(bytes, p + 4).toInt()
        val count = readU32(bytes, p + 8).toInt()
        if (count <= 0) return IntArray(0)
        if (defaultSize > 0) return IntArray(count) { defaultSize }
        val out = IntArray(count)
        for (i in 0 until count) {
            val off = p + 12 + i * 4
            if (off + 4 > box.end) break
            out[i] = readU32(bytes, off).toInt()
        }
        return out
    }

    private fun parseSenc(bytes: ByteArray, box: Mp4Box, expectedCount: Int): List<ByteArray> {
        val p = box.payloadStart
        if (p + 8 > box.end) return emptyList()
        val flags = ((bytes[p + 1].toInt() and 0xFF) shl 16) or
            ((bytes[p + 2].toInt() and 0xFF) shl 8) or
            (bytes[p + 3].toInt() and 0xFF)
        val hasSubsamples = (flags and 0x02) != 0
        val count = readU32(bytes, p + 4).toInt().coerceAtMost(expectedCount)
        var cursor = p + 8
        val list = ArrayList<ByteArray>(count)
        for (i in 0 until count) {
            if (cursor + 8 > box.end) break
            list.add(bytes.copyOfRange(cursor, cursor + 8))
            cursor += 8
            if (hasSubsamples && cursor + 2 <= box.end) {
                val subCount = ((bytes[cursor].toInt() and 0xFF) shl 8) or (bytes[cursor + 1].toInt() and 0xFF)
                cursor += 2 + subCount * 6
            }
        }
        return list
    }
}
