package com.coda.android.core.plugins

import android.os.Handler
import android.os.Looper
import com.coda.android.core.crypto.HostCrypto
import com.coda.android.core.net.DEFAULT_BROWSER_USER_AGENT
import com.coda.android.core.net.NetRequest
import com.coda.android.core.net.OkHttpNetProvider
import com.coda.android.core.sandbox.JsSandbox
import com.coda.android.core.sandbox.SandboxBridge
import com.coda.android.core.sandbox.WebViewSandboxHost
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class LxScriptMetadata(
    val name: String = "",
    val description: String = "",
    val version: String = "",
    val author: String = "",
    val homepage: String = ""
)

data class LxSourceDecl(
    val platform: String,
    val name: String,
    val qualities: List<String>
)

class LxRuntime(
    val id: String,
    private val code: String,
    private val sandboxHost: WebViewSandboxHost,
    private val netProvider: OkHttpNetProvider
) {
    val metadata: LxScriptMetadata = parseMetadata(code)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val sources = ConcurrentHashMap<String, LxSourceDecl>()
    private val pendingCalls = ConcurrentHashMap<Int, CompletableDeferred<String>>()
    private val nextCallId = AtomicInteger(1)
    private var initDeferred: CompletableDeferred<Unit>? = null
    private var sandbox: JsSandbox? = null
    @Volatile
    var isReady: Boolean = false
        private set

    fun getPlatforms(): List<LxSourceDecl> = sources.values.toList()

    fun supportsPlatform(platform: String): Boolean = sources.containsKey(platform)

    suspend fun initialize(timeoutMs: Long = 10_000L) {
        if (isReady) return
        val sb = sandboxHost.createSandbox("lx-$id")
        sandbox = sb
        val def = CompletableDeferred<Unit>()
        initDeferred = def

        val infoJson = JSONObject()
            .put("name", metadata.name)
            .put("description", metadata.description)
            .put("version", metadata.version)
            .put("author", metadata.author)
            .put("homepage", metadata.homepage)
            .put("rawScript", code)
            .toString()

        val bridge = object : SandboxBridge {
            override fun onSync(name: String, argsJson: String): String = handleSync(name, argsJson)
            override fun onAsync(name: String, callId: Int, argsJson: String) = handleAsync(name, argsJson)
            override fun onSettle(callId: Int, ok: Boolean, payloadJson: String) = handleSettle(callId, ok, payloadJson)
        }

        sb.init(bridge, infoJson)
        sb.evaluateCached("lx_preload", sandboxHost.lxPreloadScript)
        sb.evaluate(code)
        withTimeout(timeoutMs) { def.await() }
    }

    suspend fun getMusicUrl(
        lxPlatform: String,
        quality: String,
        songId: String,
        title: String,
        artist: String,
        albumName: String = "",
        timeoutMs: Long = 20_000L
    ): String {
        val sb = sandbox ?: throw IllegalStateException("洛雪音源未就绪")
        if (!isReady) throw IllegalStateException("洛雪音源未就绪")
        val callId = nextCallId.getAndIncrement()
        val def = CompletableDeferred<String>()
        pendingCalls[callId] = def

        val musicInfo = JSONObject()
            .put("songmid", songId)
            .put("name", title)
            .put("singer", artist)
        if (albumName.isNotBlank()) musicInfo.put("albumName", albumName)
        val payload = JSONObject()
            .put("source", lxPlatform)
            .put("action", "musicUrl")
            .put("info", JSONObject().put("type", quality).put("musicInfo", musicInfo))
            .toString()

        sb.invoke(callId, "", "", "", payload)
        return try {
            withTimeout(timeoutMs) { def.await() }
        } finally {
            pendingCalls.remove(callId)
        }
    }

    fun dispose() {
        isReady = false
        initDeferred?.cancel()
        initDeferred = null
        pendingCalls.values.forEach { it.cancel() }
        pendingCalls.clear()
        sources.clear()
        sandbox?.dispose()
        sandbox = null
    }

    private fun handleSettle(callId: Int, ok: Boolean, payloadJson: String) {
        val def = pendingCalls.remove(callId) ?: return
        val obj = try { JSONObject(payloadJson) } catch (_: Exception) { null }
        if (ok) {
            val url = obj?.optString("url") ?: ""
            if (url.isNotBlank()) def.complete(url)
            else def.completeExceptionally(IllegalStateException("洛雪音源未返回有效 URL"))
        } else {
            def.completeExceptionally(IllegalStateException(obj?.optString("message") ?: "洛雪音源调用失败"))
        }
    }

    private fun handleSync(name: String, argsJson: String): String {
        val args = try { JSONArray(argsJson) } catch (_: Exception) { JSONArray() }
        return try {
            val v: Any? = when (name) {
                "timer" -> {
                    val timerId = args.optInt(0, 0)
                    val delay = args.optLong(1, 0L).coerceAtLeast(0L)
                    mainHandler.postDelayed({ sandbox?.fireTimer(timerId) }, delay)
                    null
                }
                "lx.md5" -> HostCrypto.encodeHex(HostCrypto.hash("md5", args.optString(0).toByteArray(Charsets.UTF_8)))
                "lx.aesEncrypt" -> {
                    val data = HostCrypto.decodeBase64(args.optString(0))
                    val key = HostCrypto.decodeBase64(args.optString(1))
                    val ivStr = args.optString(2)
                    val iv = if (ivStr.isNotEmpty()) HostCrypto.decodeBase64(ivStr) else ByteArray(0)
                    val rawMode = args.optString(3, "aes-128-cbc").lowercase()
                    val mode = when {
                        rawMode.contains("ecb") -> "ecb"
                        rawMode.contains("ctr") -> "ctr"
                        else -> "cbc"
                    }
                    val padding = mode != "ctr" && !rawMode.contains("nopadding")
                    HostCrypto.encodeBase64(HostCrypto.cipher("aes", mode, true, data, key, iv, padding))
                }
                "lx.rsaEncrypt" -> {
                    val data = HostCrypto.decodeBase64(args.optString(0))
                    val pubKey = args.optString(1)
                    HostCrypto.encodeBase64(HostCrypto.rsaEncrypt(data, pubKey, "none"))
                }
                else -> throw IllegalArgumentException("不支持的 LX 同步调用：$name")
            }
            JSONObject().put("ok", true).put("value", v ?: JSONObject.NULL).toString()
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("error", JSONObject().put("message", e.message ?: "error")).toString()
        }
    }

    private fun handleAsync(name: String, argsJson: String) {
        val args = try { JSONArray(argsJson) } catch (_: Exception) { JSONArray() }
        val payload = args.optJSONObject(0) ?: JSONObject()
        if (name == "lx.inited") {
            sources.clear()
            val srcMap = payload.optJSONObject("sources")
            if (srcMap != null) {
                for (k in srcMap.keys()) {
                    val s = srcMap.optJSONObject(k) ?: continue
                    val qArr = s.optJSONArray("qualitys") ?: JSONArray()
                    val qs = (0 until qArr.length()).map { qArr.optString(it) }
                    sources[k] = LxSourceDecl(k, s.optString("name", k), qs)
                }
            }
            isReady = true
            initDeferred?.complete(Unit)
            return
        }
        if (name == "lx.request") {
            val reqId = payload.optString("id")
            val url = payload.optString("url")
            val method = payload.optString("method", "GET")
            val headers = linkedMapOf<String, String>()
            payload.optJSONObject("headers")?.let { h ->
                for (k in h.keys()) headers[k] = h.optString(k)
            }
            if (headers.keys.none { it.equals("user-agent", ignoreCase = true) }) {
                headers["User-Agent"] = DEFAULT_BROWSER_USER_AGENT
            }
            var bodyText: String? = null
            when (val rawBody = payload.opt("body")) {
                is String -> bodyText = rawBody
                is JSONObject -> {
                    bodyText = rawBody.toString()
                    if (headers.keys.none { it.equals("content-type", ignoreCase = true) }) {
                        headers["Content-Type"] = "application/json"
                    }
                }
            }
            payload.optJSONObject("form")?.let { form ->
                val pairs = mutableListOf<String>()
                for (k in form.keys()) {
                    pairs.add("${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(form.optString(k), "UTF-8")}")
                }
                bodyText = pairs.joinToString("&")
                if (headers.keys.none { it.equals("content-type", ignoreCase = true) }) {
                    headers["Content-Type"] = "application/x-www-form-urlencoded"
                }
            }
            val binary = payload.optBoolean("binary", false)
            val req = NetRequest(
                url = url,
                method = method,
                headers = headers,
                bodyText = bodyText,
                timeoutMs = resolveNetTimeoutMs(payload.optLong("timeout", 0L), defaultMs = 15_000L, maxMs = 30_000L)
            )
            scope.launch {
                try {
                    val res = netProvider.fetch(req)
                    val hJson = JSONObject()
                    res.headers.forEach { (k, v) -> hJson.put(k, v) }
                    val respObj = JSONObject()
                        .put("statusCode", res.status)
                        .put("statusMessage", res.statusText)
                        .put("headers", hJson)
                    if (binary) {
                        val b64 = res.bodyBase64.ifEmpty {
                            HostCrypto.encodeBase64((res.bodyText ?: "").toByteArray(Charsets.UTF_8))
                        }
                        respObj.put("bodyBase64", b64)
                    } else {
                        val text = res.bodyText ?: String(HostCrypto.decodeBase64(res.bodyBase64), Charsets.UTF_8)
                        respObj.put("body", text)
                    }
                    sandbox?.settleAsync(0, true, JSONObject().put("id", reqId).put("response", respObj).toString())
                } catch (e: Exception) {
                    sandbox?.settleAsync(0, false, JSONObject().put("id", reqId).put("error", e.message ?: "error").toString())
                }
            }
        }
    }

    companion object {
        fun parseMetadata(code: String): LxScriptMetadata {
            val block = Regex("""/\*[\s\S]*?\*/""").find(code.take(4096))?.value ?: code.take(2048)
            var name = ""
            var desc = ""
            var version = ""
            var author = ""
            var homepage = ""
            val tagRegex = Regex("""@([a-zA-Z]+)\s+(.+)$""")
            for (line in block.lines()) {
                val m = tagRegex.find(line) ?: continue
                val key = m.groupValues[1].lowercase()
                val value = m.groupValues[2].replace(Regex("""\*/\s*$"""), "").trim()
                when (key) {
                    "name" -> if (name.isEmpty()) name = value
                    "description" -> if (desc.isEmpty()) desc = value
                    "version" -> if (version.isEmpty()) version = value
                    "author" -> if (author.isEmpty()) author = value
                    "homepage" -> if (homepage.isEmpty()) homepage = value
                }
            }
            return LxScriptMetadata(name, desc, version, author, homepage)
        }
    }
}
