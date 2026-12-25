package com.coda.android.core.sandbox

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

interface SandboxBridge {
    fun onSync(name: String, argsJson: String): String
    fun onAsync(name: String, callId: Int, argsJson: String)
    fun onSettle(callId: Int, ok: Boolean, payloadJson: String)
}

interface JsSandbox {
    suspend fun init(bridge: SandboxBridge, setupJson: String)
    suspend fun evaluateCached(cacheKey: String, script: String)
    suspend fun evaluate(script: String)
    fun invoke(callId: Int, sourceId: String, capability: String, member: String, argsJson: String)
    fun settleAsync(callId: Int, ok: Boolean, valueJson: String)
    fun fireTimer(timerId: Int)
    fun deactivate()
    fun dispose()
}

private const val SCRIPT_CHUNK_SIZE = 256 * 1024
private const val SANDBOX_URL = "file:///android_asset/sandbox.html"

/**
 * 全局唯一离屏 Android WebView + 多隐藏 iframe 隔离沙箱宿主（直接复用鸿蒙版 sandbox.html）。
 */
class WebViewSandboxHost(private val appContext: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val bridges = ConcurrentHashMap<String, SandboxBridge>()
    private val cachedPreloads = ConcurrentHashMap.newKeySet<String>()
    private val slotCounter = AtomicInteger(1)
    private val readyMutex = Mutex()
    private val preloadMutex = Mutex()

    @Volatile
    private var webView: WebView? = null
    @Volatile
    private var readyDeferred: CompletableDeferred<Unit>? = null
    @Volatile
    private var isPageFinished: Boolean = false
    @Volatile
    private var onCrashCallback: (() -> Unit)? = null

    val pluginPreloadScript: String by lazy {
        appContext.assets.open("plugin_preload.js").bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    val lxPreloadScript: String by lazy {
        appContext.assets.open("lx_preload.js").bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    fun setOnCrashCallback(cb: (() -> Unit)?) {
        onCrashCallback = cb
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun attachOrCreateWebView(): WebView {
        val existing = webView
        if (existing != null) return existing
        isPageFinished = false
        if (readyDeferred == null || readyDeferred?.isCompleted == true || readyDeferred?.isCancelled == true) {
            readyDeferred = CompletableDeferred()
        }
        val wv = WebView(appContext).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = false
            settings.allowFileAccess = true
            settings.allowContentAccess = false
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            addJavascriptInterface(MuxProxy(), "__coda_mux__")
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    if (url != null && url.contains("sandbox.html")) {
                        isPageFinished = true
                        readyDeferred?.complete(Unit)
                    }
                }

                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val u = request?.url?.toString() ?: return false
                    return !u.startsWith("file:///android_asset/")
                }

                override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                    handleCrash()
                    return true
                }
            }
            loadUrl(SANDBOX_URL)
        }
        webView = wv
        return wv
    }

    private fun handleCrash() {
        isPageFinished = false
        readyDeferred?.completeExceptionally(IllegalStateException("WebView 渲染进程已退出"))
        readyDeferred = null
        bridges.clear()
        cachedPreloads.clear()
        webView?.let { old ->
            try { old.destroy() } catch (_: Exception) {}
        }
        webView = null
        onCrashCallback?.invoke()
    }

    suspend fun ensureReady() {
        if (webView != null && isPageFinished) {
            return
        }
        readyMutex.withLock {
            if (webView != null && isPageFinished) {
                return
            }
            val existingDef = readyDeferred
            if (existingDef != null && existingDef.isCompleted && !existingDef.isCancelled) {
                return
            }
            val def = if (existingDef == null || existingDef.isCancelled) {
                CompletableDeferred<Unit>().also { readyDeferred = it }
            } else {
                existingDef
            }
            withContext(Dispatchers.Main) {
                attachOrCreateWebView()
            }
            if (isPageFinished) {
                def.complete(Unit)
                return
            }
            // 兜底探测：防止极早阶段 onPageFinished 已触发但回调未命中
            val probedOk = try {
                evalHost("window.__coda_host__ ? window.__coda_host__.isReady() : 'NO'") == "OK"
            } catch (_: Exception) {
                false
            }
            if (probedOk) {
                isPageFinished = true
                def.complete(Unit)
                return
            }
            withTimeout(15_000L) {
                def.await()
            }
        }
    }

    fun nextSlotId(prefix: String): String = "$prefix-${slotCounter.getAndIncrement()}"

    fun registerBridge(slotId: String, bridge: SandboxBridge) {
        bridges[slotId] = bridge
    }

    fun unregisterBridge(slotId: String) {
        bridges.remove(slotId)
    }

    suspend fun evalHost(expression: String): String = withContext(Dispatchers.Main) {
        val wv = webView ?: throw IllegalStateException("沙箱 WebView 未挂载")
        val def = CompletableDeferred<String>()
        wv.evaluateJavascript(expression) { raw ->
            def.complete(unwrapJsString(raw ?: "null"))
        }
        withTimeout(15_000L) { def.await() }
    }

    suspend fun checkHostOk(expression: String) {
        val res = evalHost(expression)
        if (res != "OK") {
            throw IllegalStateException(if (res.startsWith("ERR:")) res.substring(4) else "沙箱执行异常：$res")
        }
    }

    fun evalHostFireAndForget(expression: String) {
        mainHandler.post {
            webView?.evaluateJavascript(expression, null)
        }
    }

    suspend fun ensurePreloadCached(cacheKey: String, script: String) {
        if (cacheKey in cachedPreloads) return
        preloadMutex.withLock {
            if (cacheKey in cachedPreloads) return
            val keyJson = JSONObject.quote(cacheKey)
            val hasRes = evalHost("window.__coda_host__.hasPreload($keyJson)")
            if (hasRes == "YES") {
                cachedPreloads.add(cacheKey)
                return
            }
            try {
                var offset = 0
                while (offset < script.length) {
                    val end = minOf(offset + SCRIPT_CHUNK_SIZE, script.length)
                    val chunk = script.substring(offset, end)
                    checkHostOk("window.__coda_host__.pushPreloadChunk($keyJson, ${JSONObject.quote(chunk)})")
                    offset = end
                }
                checkHostOk("window.__coda_host__.commitPreload($keyJson)")
                cachedPreloads.add(cacheKey)
            } catch (e: Exception) {
                evalHostFireAndForget("window.__coda_host__.clearPreloadChunks($keyJson)")
                throw e
            }
        }
    }

    fun createSandbox(prefix: String): JsSandbox = WebViewJsSandbox(this, prefix)

    private fun unwrapJsString(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.length >= 2 && trimmed.startsWith('"') && trimmed.endsWith('"')) {
            return try {
                JSONObject("{\"v\":$trimmed}").getString("v")
            } catch (_: Exception) {
                trimmed
            }
        }
        return trimmed
    }

    inner class MuxProxy {
        @JavascriptInterface
        fun syncJson(slotId: String, name: String, argsJson: String): String {
            val bridge = bridges[slotId]
                ?: return """{"ok":false,"error":{"code":"cancelled","message":"沙箱已销毁"}}"""
            return bridge.onSync(name, argsJson)
        }

        @JavascriptInterface
        fun asyncJson(slotId: String, name: String, callId: Int, argsJson: String) {
            bridges[slotId]?.onAsync(name, callId, argsJson)
        }

        @JavascriptInterface
        fun settleJson(slotId: String, callId: Int, ok: Boolean, payloadJson: String) {
            bridges[slotId]?.onSettle(callId, ok, payloadJson)
        }
    }
}

class WebViewJsSandbox(
    private val host: WebViewSandboxHost,
    private val prefix: String
) : JsSandbox {
    private var slotId: String = ""

    override suspend fun init(bridge: SandboxBridge, setupJson: String) {
        host.ensureReady()
        slotId = host.nextSlotId(prefix)
        host.registerBridge(slotId, bridge)
        host.checkHostOk("window.__coda_host__.createSlot(${JSONObject.quote(slotId)}, ${JSONObject.quote(setupJson)})")
    }

    override suspend fun evaluateCached(cacheKey: String, script: String) {
        host.ensurePreloadCached(cacheKey, script)
        host.checkHostOk("window.__coda_host__.evalPreload(${JSONObject.quote(slotId)}, ${JSONObject.quote(cacheKey)})")
    }

    override suspend fun evaluate(script: String) {
        if (script.length <= SCRIPT_CHUNK_SIZE) {
            host.checkHostOk("window.__coda_host__.evalSlot(${JSONObject.quote(slotId)}, ${JSONObject.quote(script)})")
            return
        }
        var offset = 0
        while (offset < script.length) {
            val end = minOf(offset + SCRIPT_CHUNK_SIZE, script.length)
            val chunk = script.substring(offset, end)
            host.checkHostOk("window.__coda_host__.pushChunk(${JSONObject.quote(slotId)}, ${JSONObject.quote(chunk)})")
            offset = end
        }
        host.checkHostOk("window.__coda_host__.evalChunks(${JSONObject.quote(slotId)})")
    }

    override fun invoke(callId: Int, sourceId: String, capability: String, member: String, argsJson: String) {
        host.evalHostFireAndForget(
            "window.__coda_host__.invokeSlot(${JSONObject.quote(slotId)}, $callId, ${JSONObject.quote(sourceId)}, ${JSONObject.quote(capability)}, ${JSONObject.quote(member)}, ${JSONObject.quote(argsJson)})"
        )
    }

    override fun settleAsync(callId: Int, ok: Boolean, valueJson: String) {
        host.evalHostFireAndForget(
            "window.__coda_host__.settleSlot(${JSONObject.quote(slotId)}, $callId, $ok, ${JSONObject.quote(valueJson)})"
        )
    }

    override fun fireTimer(timerId: Int) {
        host.evalHostFireAndForget("window.__coda_host__.timerSlot(${JSONObject.quote(slotId)}, $timerId)")
    }

    override fun deactivate() {
        if (slotId.isNotEmpty()) {
            host.evalHostFireAndForget("window.__coda_host__.deactivateSlot(${JSONObject.quote(slotId)})")
        }
    }

    override fun dispose() {
        if (slotId.isNotEmpty()) {
            val id = slotId
            slotId = ""
            host.unregisterBridge(id)
            host.evalHostFireAndForget("window.__coda_host__.destroySlot(${JSONObject.quote(id)})")
        }
    }
}
