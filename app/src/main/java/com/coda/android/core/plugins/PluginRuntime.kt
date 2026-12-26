package com.coda.android.core.plugins

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.coda.android.core.crypto.HostCrypto
import com.coda.android.core.decryption.ContentDecryption
import com.coda.android.core.decryption.LyricDecryption
import com.coda.android.core.model.PluginManifest
import com.coda.android.core.model.WebSessionRequest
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class RegisteredSourceInfo(
    val id: String,
    val capabilities: Map<String, Set<String>>,
    val valuesJsonMap: Map<String, String> = emptyMap()
)

internal fun resolveNetTimeoutMs(
    rawTimeoutMs: Long,
    defaultMs: Long = 20_000L,
    maxMs: Long = 60_000L
): Long = if (rawTimeoutMs > 0L) rawTimeoutMs.coerceIn(3_000L, maxMs) else defaultMs

internal fun normalizeBytesLike(raw: Any?): ByteArray = when (raw) {
    null, JSONObject.NULL -> ByteArray(0)
    is String -> raw.toByteArray(Charsets.UTF_8)
    is JSONObject -> when {
        raw.has("__codaBytes") && !raw.isNull("__codaBytes") -> HostCrypto.decodeBase64(raw.optString("__codaBytes"))
        raw.has("base64") && !raw.isNull("base64") -> HostCrypto.decodeBase64(raw.optString("base64"))
        raw.has("hex") && !raw.isNull("hex") -> HostCrypto.decodeHex(raw.optString("hex"))
        else -> ByteArray(0)
    }
    is JSONArray -> ByteArray(raw.length()) { raw.optInt(it).toByte() }
    else -> ByteArray(0)
}

class PluginRuntime(
    private val context: Context,
    val manifest: PluginManifest,
    private val scriptSource: String,
    private val localesJson: String,
    private val sandboxHost: WebViewSandboxHost,
    private val netProvider: OkHttpNetProvider,
    private val onLog: (pluginId: String, level: String, message: String) -> Unit,
    private val onToast: (String) -> Unit,
    private val onOpenWebSession: (WebSessionRequest) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val cookieJar = CookieJar(context.getSharedPreferences("coda_plugin_cookies_${manifest.id}", Context.MODE_PRIVATE))
    private val storagePrefs: SharedPreferences =
        context.getSharedPreferences("coda_plugin_storage_${manifest.id}", Context.MODE_PRIVATE)
    private val secretPrefs: SharedPreferences =
        context.getSharedPreferences("coda_plugin_secrets_${manifest.id}", Context.MODE_PRIVATE)

    private val registeredSources = ConcurrentHashMap<String, RegisteredSourceInfo>()
    private val pendingCalls = ConcurrentHashMap<Int, CompletableDeferred<String>>()
    private val nextCallId = AtomicInteger(1)
    private var sandbox: JsSandbox? = null
    @Volatile
    var isActive: Boolean = false
        private set

    fun getRegisteredSource(sourceId: String): RegisteredSourceInfo? = registeredSources[sourceId]

    fun listSourceIds(): List<String> = registeredSources.keys.toList()

    suspend fun activate(timeoutMs: Long = 15_000L) {
        if (isActive) return
        val sb = sandboxHost.createSandbox("pl-${manifest.id}")
        sandbox = sb

        val sourcesObj = JSONObject()
        for (s in manifest.sources) {
            sourcesObj.put(s.id, JSONObject().put("requires", JSONArray(s.requires)))
        }
        val deviceObj = JSONObject()
            .put("platform", "android")
            .put("osVersion", Build.VERSION.RELEASE ?: "14")
            .put("appVersion", "0.1.0")
            .put("language", "zh-Hans")
            .put("deviceId", "android-${manifest.id.hashCode().toUInt().toString(16)}")

        val setupJson = JSONObject()
            .put("hostVersion", "0.1.7")
            .put("pluginID", manifest.id)
            .put("pluginVersion", manifest.version)
            .put("language", "zh-Hans")
            .put("locales", try { JSONObject(localesJson) } catch (_: Exception) { JSONObject() })
            .put("sources", sourcesObj)
            .put("device", deviceObj)
            .toString()

        val bridge = object : SandboxBridge {
            override fun onSync(name: String, argsJson: String): String = handleSync(name, argsJson)
            override fun onAsync(name: String, callId: Int, argsJson: String) = handleAsync(name, callId, argsJson)
            override fun onSettle(callId: Int, ok: Boolean, payloadJson: String) = handleSettle(callId, ok, payloadJson)
        }

        sb.init(bridge, setupJson)
        sb.evaluateCached("plugin_preload", sandboxHost.pluginPreloadScript)
        sb.evaluate(scriptSource)

        val callId = nextCallId.getAndIncrement()
        val def = CompletableDeferred<String>()
        pendingCalls[callId] = def
        isActive = true
        sb.invoke(callId, "", "", "__coda_activate__", "[]")
        try {
            withTimeout(timeoutMs) { def.await() }
        } catch (e: Exception) {
            isActive = false
            pendingCalls.remove(callId)
            onLog(manifest.id, "error", "激活失败：${e.message}")
            throw e
        }
    }

    suspend fun invokeMember(
        sourceId: String,
        capability: String,
        member: String,
        args: JSONArray,
        timeoutMs: Long = 20_000L
    ): String {
        val sb = sandbox ?: throw IllegalStateException("插件未激活：${manifest.id}")
        if (!isActive) throw IllegalStateException("插件未激活：${manifest.id}")
        val callId = nextCallId.getAndIncrement()
        val def = CompletableDeferred<String>()
        pendingCalls[callId] = def
        sb.invoke(callId, sourceId, capability, member, args.toString())
        return try {
            withTimeout(timeoutMs) { def.await() }
        } finally {
            pendingCalls.remove(callId)
        }
    }

    fun dispose() {
        isActive = false
        sandbox?.deactivate()
        sandbox?.dispose()
        sandbox = null
        registeredSources.clear()
        pendingCalls.values.forEach { it.cancel() }
        pendingCalls.clear()
    }

    private fun handleSettle(callId: Int, ok: Boolean, payloadJson: String) {
        val def = pendingCalls.remove(callId) ?: return
        if (ok) {
            def.complete(payloadJson)
        } else {
            val msg = try {
                JSONObject(payloadJson).optString("message", payloadJson)
            } catch (_: Exception) {
                payloadJson
            }
            def.completeExceptionally(IllegalStateException(msg))
        }
    }

    private fun handleSync(name: String, argsJson: String): String {
        val args = try { JSONArray(argsJson) } catch (_: Exception) { JSONArray() }
        return try {
            val value = dispatchSync(name, args)
            JSONObject().put("ok", true).put("value", value ?: JSONObject.NULL).toString()
        } catch (e: Exception) {
            JSONObject().put("ok", false)
                .put("error", JSONObject().put("code", "script").put("message", e.message ?: "error"))
                .toString()
        }
    }

    private fun packBytes(bytes: ByteArray): JSONObject =
        JSONObject().put("__codaBytes", HostCrypto.encodeBase64(bytes))

    private fun unpackBytes(raw: Any?): ByteArray = normalizeBytesLike(raw)

    private fun dispatchSync(name: String, args: JSONArray): Any? = when (name) {
        "log" -> {
            onLog(manifest.id, args.optString(0, "info"), args.optString(1, ""))
            null
        }
        "timer" -> {
            val timerId = args.optInt(0, 0)
            val delayMs = args.optLong(1, 0L).coerceAtLeast(0L)
            mainHandler.postDelayed({
                if (isActive) sandbox?.fireTimer(timerId)
            }, delayMs)
            null
        }
        "sources.register" -> {
            val sourceId = args.optString(0)
            val desc = args.optJSONObject(1) ?: throw IllegalArgumentException("无效音源描述")
            val capsObj = desc.optJSONObject("capabilities") ?: JSONObject()
            val capsMap = mutableMapOf<String, Set<String>>()
            val valuesMap = mutableMapOf<String, String>()
            for (capKey in capsObj.keys()) {
                val info = capsObj.optJSONObject(capKey) ?: continue
                val membersArr = info.optJSONArray("members") ?: JSONArray()
                val set = mutableSetOf<String>()
                for (i in 0 until membersArr.length()) set.add(membersArr.optString(i))
                capsMap[capKey] = set
                info.optJSONObject("values")?.let { valuesMap[capKey] = it.toString() }
            }
            registeredSources[sourceId] = RegisteredSourceInfo(sourceId, capsMap, valuesMap)
            null
        }
        "utf8.encode" -> packBytes(args.optString(0).toByteArray(Charsets.UTF_8))
        "latin1.encode" -> packBytes(args.optString(0).toByteArray(Charsets.ISO_8859_1))
        "text.decode" -> {
            val bytes = unpackBytes(args.opt(0))
            val label = args.optString(1, "utf-8").lowercase()
            if (label in listOf("latin1", "iso-8859-1", "binary")) String(bytes, Charsets.ISO_8859_1)
            else String(bytes, Charsets.UTF_8)
        }
        "base64.encode" -> HostCrypto.encodeBase64(unpackBytes(args.opt(0)), args.optBoolean(1, false))
        "base64.decode" -> packBytes(HostCrypto.decodeBase64(args.optString(0)))
        "atob" -> String(HostCrypto.decodeBase64(args.optString(0)), Charsets.ISO_8859_1)
        "btoa" -> HostCrypto.encodeBase64(args.optString(0).toByteArray(Charsets.ISO_8859_1))
        "hex.encode" -> HostCrypto.encodeHex(unpackBytes(args.opt(0)))
        "hex.decode" -> packBytes(HostCrypto.decodeHex(args.optString(0)))
        "zlib.inflate" -> packBytes(HostCrypto.inflate(unpackBytes(args.opt(0)), args.optString(1, "zlib")))
        "zlib.deflate" -> packBytes(HostCrypto.deflate(unpackBytes(args.opt(0)), args.optString(1, "zlib")))
        "bytes.concat" -> {
            val parts = args.optJSONArray(0) ?: JSONArray()
            val arrays = (0 until parts.length()).map { unpackBytes(parts.opt(it)) }
            val merged = ByteArray(arrays.sumOf { it.size })
            var pos = 0
            for (a in arrays) {
                System.arraycopy(a, 0, merged, pos, a.size)
                pos += a.size
            }
            packBytes(merged)
        }
        "hash" -> packBytes(HostCrypto.hash(args.optString(0), unpackBytes(args.opt(1))))
        "hmac" -> packBytes(HostCrypto.hmac(args.optString(0), unpackBytes(args.opt(1)), unpackBytes(args.opt(2))))
        "cipher" -> {
            val spec = args.optJSONObject(0) ?: throw IllegalArgumentException("无效加解密参数")
            packBytes(
                HostCrypto.cipher(
                    algorithm = spec.optString("algorithm", "aes"),
                    mode = spec.optString("mode", "cbc"),
                    encrypt = spec.optBoolean("encrypt", true),
                    data = unpackBytes(spec.opt("data")),
                    key = unpackBytes(spec.opt("key")),
                    iv = unpackBytes(spec.opt("iv")),
                    padding = spec.optBoolean("padding", true),
                    aad = unpackBytes(spec.opt("aad")),
                    tag = unpackBytes(spec.opt("tag"))
                )
            )
        }
        "rsa" -> packBytes(HostCrypto.rsaEncrypt(unpackBytes(args.opt(0)), args.optString(1), args.optString(2, "pkcs1")))
        "random" -> packBytes(HostCrypto.randomBytes(args.optInt(0, 0)))
        "uuid" -> HostCrypto.uuid()
        "decrypt.schemes" -> JSONObject()
            .put("audio", JSONArray(listOf("qmc", "qishui")))
            .put("lyrics", JSONArray(listOf("qrc", "krc", "lrcx")))
        "decrypt.lyrics" -> ContentDecryption.decryptLyrics(
            args.optString(0),
            args.optString(1)
        ) { HostCrypto.inflate(it, "zlib") }
        "decrypt.lrcxFactors" -> LyricDecryption.extractLrcxFactors(args.optString(0))
        "decrypt.lrcxTiming" -> {
            val t = LyricDecryption.decodeLrcxWordTiming(args.optInt(0), args.optInt(1), args.optInt(2, 11))
            if (t == null) null else JSONObject().put("start", t.start).put("duration", t.duration)
        }
        "cookies.list" -> {
            val arr = JSONArray()
            for (c in cookieJar.list(args.optString(0).takeIf(String::isNotBlank))) {
                arr.put(JSONObject().put("name", c.name).put("value", c.value).put("domain", c.domain).put("path", c.path))
            }
            arr
        }
        "cookies.set" -> {
            val obj = args.optJSONObject(0)
            if (obj != null) {
                cookieJar.set(
                    CookieEntry(
                        name = obj.optString("name"),
                        value = obj.optString("value"),
                        domain = obj.optString("domain"),
                        path = obj.optString("path", "/"),
                        expires = if (obj.has("expires") && !obj.isNull("expires")) obj.optLong("expires") else null
                    )
                )
            }
            null
        }
        "cookies.remove" -> {
            cookieJar.remove(args.optString(0).takeIf(String::isNotBlank), args.optString(1).takeIf(String::isNotBlank))
            null
        }
        "storage.get" -> {
            val raw = storagePrefs.getString(args.optString(0), null) ?: return null
            try { JSONObject("{\"v\":$raw}").get("v") } catch (_: Exception) { raw }
        }
        "storage.set" -> {
            val key = args.optString(0)
            val value = if (args.isNull(1)) null else args.optString(1)
            if (value == null) storagePrefs.edit().remove(key).apply()
            else storagePrefs.edit().putString(key, value).apply()
            null
        }
        "storage.keys" -> JSONArray(storagePrefs.all.keys.toList())
        "secrets.get" -> secretPrefs.getString(args.optString(0), null)
        "secrets.set" -> {
            val key = args.optString(0)
            val value = if (args.isNull(1)) null else args.optString(1)
            if (value == null) secretPrefs.edit().remove(key).apply()
            else secretPrefs.edit().putString(key, value).apply()
            null
        }
        "ui.toast" -> {
            onToast(args.optString(0))
            null
        }
        else -> throw IllegalArgumentException("未知的同步宿主方法：$name")
    }

    private fun handleAsync(name: String, callId: Int, argsJson: String) {
        val args = try { JSONArray(argsJson) } catch (_: Exception) { JSONArray() }
        when (name) {
            "net.fetch" -> handleNetFetch(callId, args)
            "ui.webSession", "ui.openPage" -> handleWebSession(callId, args)
            else -> sandbox?.settleAsync(
                callId,
                false,
                JSONObject().put("code", "unsupported").put("message", "暂不支持：$name").toString()
            )
        }
    }

    private fun readStringOrList(opts: JSONObject, vararg keys: String): List<String> {
        val out = mutableListOf<String>()
        for (key in keys) {
            if (!opts.has(key) || opts.isNull(key)) continue
            val raw = opts.opt(key)
            when (raw) {
                is String -> if (raw.isNotBlank()) out.add(raw)
                is JSONArray -> for (i in 0 until raw.length()) {
                    raw.optString(i).takeIf(String::isNotBlank)?.let(out::add)
                }
            }
        }
        return out.distinct()
    }

    private fun handleWebSession(callId: Int, args: JSONArray) {
        val opts = args.optJSONObject(0) ?: JSONObject()
        val url = opts.optString("url")
        val title = opts.optString("title", manifest.name)
        val domains = readStringOrList(opts, "cookieDomains")
        val finishCookies = readStringOrList(opts, "finishCookies", "targetCookies").toMutableList()
        val finishPrefixes = readStringOrList(opts, "finishUrlPrefixes", "finishUrlPrefix", "closeOnUrlContains").toMutableList()
        var finishButton = opts.optString("finishButton").takeIf(String::isNotBlank)
        opts.optJSONObject("finish")?.let { finish ->
            finishCookies.addAll(readStringOrList(finish, "cookie", "cookies"))
            finishPrefixes.addAll(readStringOrList(finish, "urlPrefix", "urlPrefixes"))
            if (finishButton == null) {
                finishButton = finish.optString("button").takeIf(String::isNotBlank)
            }
        }
        val ua = opts.optString("userAgent").takeIf(String::isNotBlank)

        onOpenWebSession(
            WebSessionRequest(
                title = title,
                url = url,
                cookieDomains = domains,
                finishCookies = finishCookies.distinct(),
                finishUrlPrefixes = finishPrefixes.distinct(),
                finishButton = finishButton,
                userAgent = ua
            ) { cookies, finalUrl, cancelled ->
                if (cancelled) {
                    sandbox?.settleAsync(
                        callId,
                        false,
                        JSONObject().put("code", "cancelled").put("message", "用户已取消").toString()
                    )
                } else {
                    val cookiesArr = JSONArray()
                    for ((n, v, d) in cookies) {
                        cookiesArr.put(JSONObject().put("name", n).put("value", v).put("domain", d))
                    }
                    val res = JSONObject()
                        .put("url", finalUrl)
                        .put("cookies", cookiesArr)
                    sandbox?.settleAsync(callId, true, res.toString())
                }
            }
        )
    }

    private fun handleNetFetch(callId: Int, args: JSONArray) {
        val opts = args.optJSONObject(0)
        if (opts == null) {
            sandbox?.settleAsync(callId, false, JSONObject().put("code", "network").put("message", "无效请求").toString())
            return
        }
        val url = opts.optString("url")
        val host = PluginManifestValidator.extractUrlHost(url)
        if (host == null || !PluginManifestValidator.manifestAllowsHost(manifest, host)) {
            sandbox?.settleAsync(
                callId,
                false,
                JSONObject().put("code", "host-denied").put("message", "域名未授权：${host ?: url}").toString()
            )
            return
        }
        val headers = linkedMapOf<String, String>()
        val rawHeaders = opts.optJSONObject("headers")
        if (rawHeaders != null) {
            for (k in rawHeaders.keys()) headers[k] = rawHeaders.optString(k)
        }
        opts.optString("userAgent").takeIf(String::isNotBlank)?.let { headers["User-Agent"] = it }
        val useCookies = opts.optBoolean("cookies", true)
        if (useCookies && headers.keys.none { it.equals("cookie", ignoreCase = true) }) {
            val cHeader = cookieJar.buildCookieHeader(url)
            if (cHeader.isNotEmpty()) headers["Cookie"] = cHeader
        }
        val bodyRaw = if (args.length() > 1 && !args.isNull(1)) args.opt(1) else null
        val bodyText = if (bodyRaw is String) bodyRaw else null
        val bodyBase64 = if (bodyRaw != null && bodyRaw !is String) HostCrypto.encodeBase64(unpackBytes(bodyRaw)) else null

        val req = NetRequest(
            url = url,
            method = opts.optString("method", "GET"),
            headers = headers,
            bodyText = bodyText,
            bodyBase64 = bodyBase64,
            timeoutMs = resolveNetTimeoutMs(opts.optLong("timeout", 0L), defaultMs = 20_000L, maxMs = 60_000L),
            followRedirect = opts.optString("redirect", "follow") == "follow"
        )
        scope.launch {
            try {
                val res = netProvider.fetch(req)
                if (useCookies && res.setCookies.isNotEmpty()) {
                    cookieJar.applySetCookieHeaders(res.url.ifBlank { url }, res.setCookies)
                }
                val hJson = JSONObject()
                res.headers.forEach { (k, v) -> hJson.put(k, v) }
                val resJson = JSONObject()
                    .put("url", res.url)
                    .put("status", res.status)
                    .put("statusText", res.statusText)
                    .put("headers", hJson)
                    .put("setCookies", JSONArray(res.setCookies))
                    .put("bodyBase64", res.bodyBase64)
                if (res.bodyText != null) resJson.put("bodyText", res.bodyText)
                sandbox?.settleAsync(callId, true, resJson.toString())
            } catch (e: Exception) {
                sandbox?.settleAsync(
                    callId,
                    false,
                    JSONObject().put("code", "network").put("message", e.message ?: "network error").toString()
                )
            }
        }
    }
}
