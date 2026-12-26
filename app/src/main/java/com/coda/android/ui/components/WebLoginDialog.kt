package com.coda.android.ui.components

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.coda.android.core.model.WebSessionRequest
import com.coda.android.core.net.DEFAULT_BROWSER_USER_AGENT
import com.coda.android.ui.theme.LocalCodaPalette
import kotlinx.coroutines.delay
import java.net.URI

/**
 * 网页登录弹窗（彻底修复 QQ 音乐白屏 + 100% 对齐鸿蒙 ui.webSession 协议）：
 * - 补齐 WebChromeClient、混合内容、视口缩放、第三方 Cookie、合理 UA
 * - 拦截 wtloginmqq:// / mqqapi:// / weixin:// 等非 http(s) 唤端协议，避免落入 ERR_UNKNOWN_URL_SCHEME 白屏
 * - 同时监听 finishUrlPrefixes 与 finishCookies（页面加载完 + 1.5s 轮询）
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebLoginDialog(
    session: WebSessionRequest,
    onDismiss: () -> Unit
) {
    val palette = LocalCodaPalette.current
    val context = LocalContext.current
    var currentUrl by remember { mutableStateOf(session.url) }
    var progress by remember { mutableIntStateOf(0) }
    var finished by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    fun extractHost(raw: String): String =
        runCatching { URI(raw).host?.lowercase().orEmpty() }.getOrDefault("")

    fun captureCookies(): List<Triple<String, String, String>> {
        val cm = CookieManager.getInstance()
        val out = mutableListOf<Triple<String, String, String>>()
        val seen = mutableSetOf<String>()
        val targets = (session.cookieDomains + listOf(currentUrl, session.url)).distinct()
        for (domain in targets) {
            val u = if (domain.startsWith("http")) domain else "https://${domain.trimStart('.')}"
            val host = extractHost(u)
            val raw = cm.getCookie(u) ?: continue
            raw.split(';').forEach { pair ->
                val idx = pair.indexOf('=')
                if (idx > 0) {
                    val name = pair.substring(0, idx).trim()
                    val value = pair.substring(idx + 1).trim()
                    if (name.isNotEmpty() && seen.add("$host:$name")) {
                        out.add(Triple(name, value, host))
                    }
                }
            }
        }
        return out
    }

    fun tryComplete(finalUrl: String) {
        if (finished) return
        val cookies = captureCookies()
        val hitPrefix = session.finishUrlPrefixes.any { it.isNotBlank() && finalUrl.startsWith(it) }
        val hitCookie = session.finishCookies.isNotEmpty() && session.finishCookies.any { wanted ->
            cookies.any { (n, v, _) -> n == wanted && v.isNotBlank() }
        }
        if (hitPrefix || hitCookie) {
            finished = true
            session.onDone(cookies, finalUrl, false)
            onDismiss()
        }
    }

    // 每 500ms 轮询一次目标 Cookie（QQ/网易云部分登录页只在 JS 写入 Cookie 不触发跳转）
    LaunchedEffect(session.url) {
        while (!finished) {
            delay(500L)
            if (session.finishCookies.isNotEmpty()) {
                tryComplete(currentUrl)
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.modalScrim)
            .then(noRippleConsumeModifier()),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .height(620.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(palette.modalBg)
                .border(1.dp, palette.hairlineStrong, RoundedCornerShape(22.dp))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "取消",
                    color = palette.textSecondary,
                    fontSize = 14.sp,
                    modifier = Modifier.clickable {
                        if (!finished) {
                            finished = true
                            session.onDone(emptyList(), currentUrl, true)
                            onDismiss()
                        }
                    }.padding(4.dp)
                )
                Spacer(Modifier.weight(1f))
                Text(
                    session.title,
                    color = palette.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.weight(1f))
                Icon(
                    Icons.Rounded.Refresh,
                    contentDescription = "刷新",
                    tint = palette.textSecondary,
                    modifier = Modifier.size(22.dp).clickable { webViewRef?.reload() }.padding(2.dp)
                )
                Text(
                    session.finishButton?.takeIf(String::isNotBlank) ?: "完成登录",
                    color = palette.accent,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.clickable {
                        if (!finished) {
                            finished = true
                            session.onDone(captureCookies(), currentUrl, false)
                            onDismiss()
                        }
                    }.padding(4.dp)
                )
            }
            if (progress in 1..99) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    color = palette.accent,
                    trackColor = palette.surfaceElevated,
                    modifier = Modifier.fillMaxWidth().height(2.dp)
                )
            }
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.setSupportZoom(true)
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        settings.javaScriptCanOpenWindowsAutomatically = true
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        settings.userAgentString = session.userAgent?.takeIf(String::isNotBlank) ?: DEFAULT_BROWSER_USER_AGENT
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                progress = newProgress
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                if (!url.isNullOrBlank()) {
                                    currentUrl = url
                                    tryComplete(url)
                                }
                            }

                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val u = request?.url?.toString() ?: return false
                                // 拦截 QQ/微信等自定义 Scheme 唤端跳转，避免 WebView 报 ERR_UNKNOWN_URL_SCHEME 白屏
                                return if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) {
                                    Toast.makeText(context, "已拦截外部应用唤起，请继续在网页内完成扫码或密码登录", Toast.LENGTH_SHORT).show()
                                    true
                                } else {
                                    false
                                }
                            }
                        }
                        loadUrl(session.url)
                        webViewRef = this
                    }
                }
            )
        }
    }
}
