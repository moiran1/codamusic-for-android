package com.coda.android.core.decryption

import java.net.URLDecoder
import java.net.URLEncoder

object ContentDecryption {
    const val QMC_FRAGMENT_NAME = "coda-ekey"
    const val QISHUI_FRAGMENT_NAME = "coda-spade"

    private val ENCRYPTED_EXTENSIONS = setOf(
        "mflac", "mflac0", "mflac1", "mgg", "mgg0", "mgg1", "mggl", "mmp4"
    )

    data class SupportedSchemes(
        val audio: List<String> = listOf("qmc", "qishui"),
        val lyrics: List<String> = listOf("qrc", "krc", "lrcx")
    )

    fun supportedSchemes(): SupportedSchemes = SupportedSchemes()

    fun stripFragmentUrl(url: String): String {
        val idx = url.indexOf('#')
        return if (idx >= 0) url.substring(0, idx) else url
    }

    fun carryingKey(scheme: String, key: String, url: String): String {
        val clean = stripFragmentUrl(url)
        val name = if (scheme == "qishui") QISHUI_FRAGMENT_NAME else QMC_FRAGMENT_NAME
        return "$clean#$name=${URLEncoder.encode(key, "UTF-8")}"
    }

    fun extractFragmentValue(name: String, url: String): String? {
        val idx = url.indexOf('#')
        if (idx < 0) return null
        val raw = url.substring(idx + 1)
        val prefix = "$name="
        if (!raw.startsWith(prefix)) return null
        val value = raw.substring(prefix.length)
        return try {
            URLDecoder.decode(value, "UTF-8")
        } catch (_: Exception) {
            value
        }
    }

    fun schemeOfUrl(url: String): String? = when {
        extractFragmentValue(QMC_FRAGMENT_NAME, url) != null -> "qmc"
        extractFragmentValue(QISHUI_FRAGMENT_NAME, url) != null -> "qishui"
        else -> null
    }

    fun extractAudioKey(url: String): String? =
        extractFragmentValue(QMC_FRAGMENT_NAME, url) ?: extractFragmentValue(QISHUI_FRAGMENT_NAME, url)

    fun isEncryptedUrl(url: String): Boolean = schemeOfUrl(url) != null

    fun looksEncryptedUrl(url: String): Boolean {
        val noFrag = stripFragmentUrl(url)
        val qIdx = noFrag.indexOf('?')
        val pathPart = if (qIdx >= 0) noFrag.substring(0, qIdx) else noFrag
        val slash = pathPart.lastIndexOf('/')
        val file = if (slash >= 0) pathPart.substring(slash + 1) else pathPart
        val dot = file.lastIndexOf('.')
        if (dot < 0) return false
        return file.substring(dot + 1).lowercase() in ENCRYPTED_EXTENSIONS
    }

    fun decryptAudio(bytes: ByteArray, scheme: String, key: String): ByteArray = when (scheme) {
        "qmc" -> QMCDecryptor.decrypt(bytes, key)
        "qishui" -> QishuiDecryptor.decrypt(bytes, key)
        else -> throw IllegalArgumentException("不支持的音频加密方案：$scheme")
    }

    fun decryptLyrics(scheme: String, payload: String, inflateFn: (ByteArray) -> ByteArray): String = when (scheme) {
        "qrc" -> LyricDecryption.decryptQrc(payload, inflateFn)
            ?: throw IllegalArgumentException("QRC 歌词解密失败")
        "krc" -> LyricDecryption.decryptKrc(payload, inflateFn)
            ?: throw IllegalArgumentException("KRC 歌词解密失败")
        "lrcx" -> LyricDecryption.parseLrcx(payload).lrc
        else -> throw IllegalArgumentException("不支持的歌词加密方案：$scheme")
    }
}
