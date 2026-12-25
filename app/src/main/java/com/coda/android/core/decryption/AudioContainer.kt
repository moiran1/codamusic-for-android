package com.coda.android.core.decryption

object AudioContainer {
    fun sniff(bytes: ByteArray): String? {
        if (bytes.size < 4) return null
        // fLaC
        if (bytes[0] == 0x66.toByte() && bytes[1] == 0x4C.toByte() &&
            bytes[2] == 0x61.toByte() && bytes[3] == 0x43.toByte()
        ) return "flac"
        // OggS
        if (bytes[0] == 0x4F.toByte() && bytes[1] == 0x67.toByte() &&
            bytes[2] == 0x67.toByte() && bytes[3] == 0x53.toByte()
        ) return "ogg"
        // RIFF WAVE
        if (bytes.size >= 12 &&
            bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte() &&
            bytes[2] == 0x46.toByte() && bytes[3] == 0x46.toByte() &&
            bytes[8] == 0x57.toByte() && bytes[9] == 0x41.toByte() &&
            bytes[10] == 0x56.toByte() && bytes[11] == 0x45.toByte()
        ) return "wav"
        // MP4 / M4A (ftyp)
        if (bytes.size >= 8 &&
            bytes[4] == 0x66.toByte() && bytes[5] == 0x74.toByte() &&
            bytes[6] == 0x79.toByte() && bytes[7] == 0x70.toByte()
        ) return "m4a"
        // ID3 tag (skip to sniff FLAC or MP3)
        if (bytes.size >= 10 &&
            bytes[0] == 0x49.toByte() && bytes[1] == 0x44.toByte() && bytes[2] == 0x33.toByte()
        ) {
            val tagSize = ((bytes[6].toInt() and 0x7F) shl 21) or
                ((bytes[7].toInt() and 0x7F) shl 14) or
                ((bytes[8].toInt() and 0x7F) shl 7) or
                (bytes[9].toInt() and 0x7F)
            val bodyStart = 10 + tagSize
            if (bodyStart + 4 <= bytes.size &&
                bytes[bodyStart] == 0x66.toByte() && bytes[bodyStart + 1] == 0x4C.toByte() &&
                bytes[bodyStart + 2] == 0x61.toByte() && bytes[bodyStart + 3] == 0x43.toByte()
            ) return "flac"
            return "mp3"
        }
        // MPEG / ADTS frame sync
        if (bytes[0] == 0xFF.toByte() && (bytes[1].toInt() and 0xE0) == 0xE0) {
            val layer = (bytes[1].toInt() ushr 1) and 0x03
            return if (layer == 0) "aac" else "mp3"
        }
        return null
    }
}
