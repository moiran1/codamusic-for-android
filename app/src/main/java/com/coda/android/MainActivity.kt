package com.coda.android

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import com.coda.android.ui.screens.MainShellScreen
import com.coda.android.ui.theme.CodaTheme
import com.coda.android.ui.theme.LocalCodaPalette

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val runtime = (application as CodaApplication).runtime
        runtime.startRestore()
        handleIncomingIntent(intent, runtime)

        setContent {
            val themeId by runtime.themeId.collectAsState()
            CodaTheme(themeId = themeId) {
                val palette = LocalCodaPalette.current
                val view = LocalView.current
                SideEffect {
                    val insetsController = WindowCompat.getInsetsController(window, view)
                    insetsController.isAppearanceLightStatusBars = palette.isLight
                    insetsController.isAppearanceLightNavigationBars = palette.isLight
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    // 全局唯一离屏 WebView 沙箱宿主（1dp×1dp，零触控拦截）
                    AndroidView(
                        modifier = Modifier.size(1.dp),
                        factory = {
                            runtime.sandboxHost.attachOrCreateWebView().apply {
                                (parent as? ViewGroup)?.removeView(this)
                                alpha = 0.01f
                                isClickable = false
                                isFocusable = false
                            }
                        }
                    )
                    MainShellScreen(runtime = runtime)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val runtime = (application as CodaApplication).runtime
        handleIncomingIntent(intent, runtime)
    }

    private fun handleIncomingIntent(intent: Intent?, runtime: AppRuntime) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                intent.data?.let { runtime.importFromUri(it) }
            }
            Intent.ACTION_SEND -> {
                val streamUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (streamUri != null) {
                    runtime.importFromUri(streamUri)
                } else {
                    intent.getStringExtra(Intent.EXTRA_TEXT)?.let { runtime.importFromSharedText(it) }
                }
            }
        }
    }
}
