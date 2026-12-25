package com.coda.android.core.net

import com.coda.android.core.crypto.HostCrypto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit

const val DEFAULT_BROWSER_USER_AGENT: String =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

data class NetRequest(
    val url: String,
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val bodyText: String? = null,
    val bodyBase64: String? = null,
    val timeoutMs: Long = 20_000L,
    val followRedirect: Boolean = true
)

data class NetResponse(
    val url: String,
    val status: Int,
    val statusText: String,
    val headers: Map<String, String>,
    val setCookies: List<String>,
    val bodyBase64: String,
    val bodyText: String? = null
)

class OkHttpNetProvider {
    private val ipv4FirstDns: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            return Dns.SYSTEM.lookup(hostname).sortedBy { addr ->
                if (addr is Inet4Address) 0 else 1
            }
        }
    }

    val sharedClient: OkHttpClient = OkHttpClient.Builder()
        .dns(ipv4FirstDns)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val noRedirectClient: OkHttpClient = sharedClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    suspend fun fetch(req: NetRequest): NetResponse = withContext(Dispatchers.IO) {
        val base = if (req.followRedirect) sharedClient else noRedirectClient
        val timeout = req.timeoutMs.coerceIn(3_000L, 60_000L)
        val client = if (timeout == 30_000L) base else base.newBuilder()
            .callTimeout(timeout, TimeUnit.MILLISECONDS)
            .readTimeout(timeout, TimeUnit.MILLISECONDS)
            .build()

        val builder = Request.Builder().url(req.url)
        var hasUa = false
        var contentType: String? = null
        req.headers.forEach { (k, v) ->
            if (k.equals("user-agent", ignoreCase = true)) hasUa = true
            if (k.equals("content-type", ignoreCase = true)) contentType = v
            builder.header(k, v)
        }
        if (!hasUa) {
            builder.header("User-Agent", DEFAULT_BROWSER_USER_AGENT)
        }

        val upperMethod = req.method.uppercase()
        val body = when {
            upperMethod == "GET" || upperMethod == "HEAD" -> null
            req.bodyBase64 != null -> HostCrypto.decodeBase64(req.bodyBase64)
                .toRequestBody((contentType ?: "application/octet-stream").toMediaTypeOrNull())
            req.bodyText != null -> req.bodyText
                .toRequestBody((contentType ?: "application/json; charset=utf-8").toMediaTypeOrNull())
            else -> ByteArray(0).toRequestBody(null)
        }
        builder.method(upperMethod, body)

        client.newCall(builder.build()).execute().use { resp ->
            val rawBytes = resp.body?.bytes() ?: ByteArray(0)
            val headerMap = LinkedHashMap<String, String>()
            val setCookies = mutableListOf<String>()
            for (i in 0 until resp.headers.size) {
                val name = resp.headers.name(i)
                val value = resp.headers.value(i)
                if (name.equals("set-cookie", ignoreCase = true)) {
                    setCookies.add(value)
                }
                headerMap[name] = value
                headerMap[name.lowercase()] = value
            }
            val ct = (resp.header("Content-Type") ?: "").lowercase()
            val isText = rawBytes.size <= 4 * 1024 * 1024 && (
                ct.contains("json") || ct.contains("text") || ct.contains("xml") ||
                    ct.contains("javascript") || ct.contains("urlencoded") || ct.isEmpty()
                )
            val bodyText = if (isText) {
                try {
                    String(rawBytes, Charsets.UTF_8)
                } catch (_: Exception) {
                    null
                }
            } else {
                null
            }
            NetResponse(
                url = resp.request.url.toString(),
                status = resp.code,
                statusText = resp.message,
                headers = headerMap,
                setCookies = setCookies,
                bodyBase64 = if (bodyText != null) "" else HostCrypto.encodeBase64(rawBytes),
                bodyText = bodyText
            )
        }
    }
}
