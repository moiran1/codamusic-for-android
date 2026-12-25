package com.coda.android.core.crypto

import java.util.Base64
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.Inflater
import java.io.ByteArrayInputStream
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

object HostCrypto {
    private val random = SecureRandom()

    fun encodeBase64(bytes: ByteArray, urlSafe: Boolean = false): String {
        return if (urlSafe) {
            Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        } else {
            Base64.getEncoder().encodeToString(bytes)
        }
    }

    fun decodeBase64(text: String): ByteArray {
        val cleaned = text.trim()
            .replace("\r", "")
            .replace("\n", "")
            .replace('-', '+')
            .replace('_', '/')
        if (cleaned.isEmpty()) return ByteArray(0)
        val padded = when (cleaned.length % 4) {
            2 -> "$cleaned=="
            3 -> "$cleaned="
            else -> cleaned
        }
        return Base64.getDecoder().decode(padded)
    }

    fun encodeHex(bytes: ByteArray): String {
        val chars = "0123456789abcdef"
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = chars[v ushr 4]
            out[i * 2 + 1] = chars[v and 0x0F]
        }
        return String(out)
    }

    fun decodeHex(text: String): ByteArray {
        val clean = text.trim().filter { !it.isWhitespace() }
        val len = clean.length / 2
        val out = ByteArray(len)
        for (i in 0 until len) {
            val hi = Character.digit(clean[i * 2], 16)
            val lo = Character.digit(clean[i * 2 + 1], 16)
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    fun hash(alg: String, data: ByteArray): ByteArray {
        val name = when (alg.lowercase()) {
            "md5" -> "MD5"
            "sha1", "sha-1" -> "SHA-1"
            "sha256", "sha-256" -> "SHA-256"
            "sha512", "sha-512" -> "SHA-512"
            else -> alg.uppercase()
        }
        return MessageDigest.getInstance(name).digest(data)
    }

    fun hmac(alg: String, key: ByteArray, data: ByteArray): ByteArray {
        val name = when (alg.lowercase()) {
            "md5" -> "HmacMD5"
            "sha1", "sha-1" -> "HmacSHA1"
            "sha256", "sha-256" -> "HmacSHA256"
            "sha512", "sha-512" -> "HmacSHA512"
            else -> "Hmac${alg.uppercase()}"
        }
        val mac = Mac.getInstance(name)
        mac.init(SecretKeySpec(key, name))
        return mac.doFinal(data)
    }

    fun cipher(
        algorithm: String,
        mode: String,
        encrypt: Boolean,
        data: ByteArray,
        key: ByteArray,
        iv: ByteArray,
        padding: Boolean,
        aad: ByteArray = ByteArray(0),
        tag: ByteArray = ByteArray(0)
    ): ByteArray {
        val alg = when (algorithm.lowercase()) {
            "des" -> "DES"
            "des3", "3des", "desede" -> "DESede"
            else -> "AES"
        }
        val modeName = mode.uppercase()
        val padName = if (modeName == "CTR" || modeName == "GCM" || !padding) "NoPadding" else "PKCS5Padding"
        val transformation = "$alg/$modeName/$padName"
        val cipher = Cipher.getInstance(transformation)
        val secretKey = SecretKeySpec(key, alg)
        val opMode = if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE

        when (modeName) {
            "ECB" -> cipher.init(opMode, secretKey)
            "GCM" -> {
                val spec = GCMParameterSpec(128, iv)
                cipher.init(opMode, secretKey, spec)
                if (aad.isNotEmpty()) cipher.updateAAD(aad)
                val input = if (!encrypt && tag.isNotEmpty()) data + tag else data
                return cipher.doFinal(input)
            }
            else -> cipher.init(opMode, secretKey, IvParameterSpec(iv))
        }
        return cipher.doFinal(data)
    }

    fun rsaEncrypt(data: ByteArray, publicKeyPem: String, padding: String): ByteArray {
        val base64Key = publicKeyPem
            .replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "")
            .replace("-----BEGIN RSA PUBLIC KEY-----", "")
            .replace("-----END RSA PUBLIC KEY-----", "")
            .replace(Regex("\\s+"), "")
        val keyBytes = decodeBase64(base64Key)
        val pubKey = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(keyBytes))
        val transformation = when (padding.lowercase()) {
            "none", "nopadding", "raw" -> "RSA/ECB/NoPadding"
            "oaep" -> "RSA/ECB/OAEPWithSHA-1AndMGF1Padding"
            else -> "RSA/ECB/PKCS1Padding"
        }
        val cipher = Cipher.getInstance(transformation)
        cipher.init(Cipher.ENCRYPT_MODE, pubKey)
        return if (padding.lowercase() in listOf("none", "nopadding", "raw") && data.size < 128) {
            val padded = ByteArray(128)
            System.arraycopy(data, 0, padded, 128 - data.size, data.size)
            cipher.doFinal(padded)
        } else {
            cipher.doFinal(data)
        }
    }

    fun inflate(data: ByteArray, format: String = "zlib"): ByteArray {
        return when (format.lowercase()) {
            "gzip" -> GZIPInputStream(ByteArrayInputStream(data)).use { it.readBytes() }
            "raw", "deflateraw" -> inflateWith(data, nowrap = true)
            else -> inflateWith(data, nowrap = false)
        }
    }

    private fun inflateWith(data: ByteArray, nowrap: Boolean): ByteArray {
        val inflater = Inflater(nowrap)
        try {
            inflater.setInput(data)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n > 0) out.write(buf, 0, n)
                else if (inflater.needsInput() || inflater.needsDictionary()) break
            }
            return out.toByteArray()
        } finally {
            inflater.end()
        }
    }

    fun deflate(data: ByteArray, format: String = "zlib"): ByteArray {
        return when (format.lowercase()) {
            "gzip" -> {
                val out = ByteArrayOutputStream()
                GZIPOutputStream(out).use { it.write(data) }
                out.toByteArray()
            }
            "raw", "deflateraw" -> deflateWith(data, nowrap = true)
            else -> deflateWith(data, nowrap = false)
        }
    }

    private fun deflateWith(data: ByteArray, nowrap: Boolean): ByteArray {
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, nowrap)
        try {
            deflater.setInput(data)
            deflater.finish()
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                if (n > 0) out.write(buf, 0, n)
            }
            return out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    fun randomBytes(count: Int): ByteArray {
        val buf = ByteArray(count.coerceIn(0, 4096))
        random.nextBytes(buf)
        return buf
    }

    fun uuid(): String = UUID.randomUUID().toString()
}
