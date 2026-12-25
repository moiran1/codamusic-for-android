package com.coda.android.ui.components

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.coda.android.core.model.WebSessionRequest
import com.coda.android.ui.theme.LocalCodaPalette

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebLoginDialog(
    session: WebSessionRequest,
    onDismiss: () -> Unit
) {
    val palette = LocalCodaPalette.current
    var currentUrl by remember { mutableStateOf(session.url) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    fun captureCookies(): Map<String, String> {
        val cm = CookieManager.getInstance()
        val result = linkedMapOf<String, String>()
        val targets = (session.cookieDomains + listOf(currentUrl, session.url)).distinct()
        for (domain in targets) {
            val u = if (domain.startsWith("http")) domain else "https://${domain.trimStart('.')}"
            val raw = cm.getCookie(u) ?: continue
            raw.split(';').forEach { pair ->
                val idx = pair.indexOf('=')
                if (idx > 0) {
                    result[pair.substring(0, idx).trim()] = pair.substring(idx + 1).trim()
                }
            }
        }
        return result
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.modalScrim)
            .clickable(enabled = false) {},
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .height(600.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(palette.modalBg)
                .border(1.dp, palette.hairlineStrong, RoundedCornerShape(22.dp))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "取消",
                    color = palette.textSecondary,
                    fontSize = 14.sp,
                    modifier = Modifier.clickable {
                        session.onDone(emptyMap(), currentUrl, true)
                        onDismiss()
                    }
                )
                Spacer(Modifier.weight(1f))
                Text(session.title, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                Text(
                    "完成",
                    color = palette.accent,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.clickable {
                        session.onDone(captureCookies(), currentUrl, false)
                        onDismiss()
                    }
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
                        session.userAgent?.let { settings.userAgentString = it }
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                if (!url.isNullOrBlank()) {
                                    currentUrl = url
                                    val token = session.closeOnUrlContains
                                    if (!token.isNullOrBlank() && url.contains(token)) {
                                        session.onDone(captureCookies(), url, false)
                                        onDismiss()
                                    }
                                }
                            }

                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = false
                        }
                        loadUrl(session.url)
                        webViewRef = this
                    }
                }
            )
        }
    }
}
