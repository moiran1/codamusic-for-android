package com.coda.android.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coda.android.AppRuntime
import com.coda.android.BuildConfig
import com.coda.android.core.model.AppThemeId
import com.coda.android.core.model.AudioQuality
import com.coda.android.core.model.InstalledPluginRecord
import com.coda.android.core.model.NavLayoutMode
import com.coda.android.core.model.SourceSelectionMode
import com.coda.android.core.plugins.PluginSourceIndexItem
import com.coda.android.core.plugins.PluginUpdateCandidate
import com.coda.android.core.plugins.RuntimeRunState
import com.coda.android.core.plugins.extractUrlsFromMultilineText
import com.coda.android.core.plugins.formatLxPlatformsSummary
import com.coda.android.core.plugins.isNewerVersion
import com.coda.android.core.storage.CrashReporter
import com.coda.android.ui.components.CenteredModalContainer
import com.coda.android.ui.components.CodaAsyncCover
import com.coda.android.ui.components.CodaInputBox
import com.coda.android.ui.components.CodaProgressSlider
import com.coda.android.ui.components.DraggableOrderColumn
import com.coda.android.ui.components.LogsModal
import com.coda.android.ui.components.noRippleConsumeModifier
import com.coda.android.ui.components.platformDisplayLabel
import com.coda.android.ui.theme.LocalCodaPalette
import com.coda.android.ui.theme.paletteFor
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    runtime: AppRuntime,
    bottomInsetDp: Int,
    onSubPageChange: (Boolean) -> Unit
) {
    val palette = LocalCodaPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val themeId by runtime.themeId.collectAsState()
    val followSystemTheme by runtime.followSystemTheme.collectAsState()
    val fluidBgEnabled by runtime.fluidBgEnabled.collectAsState()
    val showVolumeSlider by runtime.showVolumeSlider.collectAsState()
    val sourceMode by runtime.sourceMode.collectAsState()
    val layoutMode by runtime.navLayoutMode.collectAsState()
    val animEnabled by runtime.transitionAnimEnabled.collectAsState()
    val vinylEnabled by runtime.vinylModeEnabled.collectAsState()
    val visualizerEnabled by runtime.visualizerEnabled.collectAsState()
    val fadeDurationMs by runtime.fadeDurationMs.collectAsState()
    val lyricFontScale by runtime.lyricFontScale.collectAsState()
    val playerUi by runtime.player.uiState.collectAsState()
    val pluginVersion by runtime.pluginManager.version.collectAsState()
    val logs by runtime.pluginManager.logs.collectAsState()
    val navOrder by runtime.navTabOrder.collectAsState()
    val priorityOrder by runtime.priorityOrder.collectAsState()
    val accounts by runtime.accounts.collectAsState()
    val downloads by runtime.downloadedTracks.collectAsState()
    val savedSources by runtime.pluginSources.collectAsState()

    var activeMenu by remember { mutableStateOf("root") }
    var showLogs by remember { mutableStateOf(false) }
    var indexUrl by remember { mutableStateOf("") }
    var pluginUrl by remember { mutableStateOf("") }
    var lxUrlsText by remember { mutableStateOf("") }
    var showLxPasteDialog by remember { mutableStateOf(false) }
    var lxPasteCode by remember { mutableStateOf("") }
    var sourceItems by remember { mutableStateOf<List<PluginSourceIndexItem>>(emptyList()) }
    var updateCandidates by remember { mutableStateOf<List<PluginUpdateCandidate>>(emptyList()) }
    var checkingUpdates by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var installingUrls by remember { mutableStateOf(setOf<String>()) }
    var batchInstalling by remember { mutableStateOf(false) }
    var batchProgressText by remember { mutableStateOf("") }
    var lastCrashReport by remember { mutableStateOf(CrashReporter.readLastCrash(context)) }

    fun readClipboardText(): String {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return ""
        val clip = cm.primaryClip ?: return ""
        if (clip.itemCount <= 0) return ""
        return clip.getItemAt(0).coerceToText(context)?.toString()?.trim().orEmpty()
    }

    fun copyToClipboard(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    fun setMenu(next: String) {
        activeMenu = next
        onSubPageChange(next != "root")
    }

    fun importLxUrls(rawUrls: List<String>, clearInputOnSuccess: Boolean = false) {
        if (rawUrls.isEmpty()) {
            runtime.showToast("未识别到有效的 http/https 链接")
            return
        }
        scope.launch {
            busy = true
            var okCount = 0
            var failCount = 0
            for (u in rawUrls) {
                val res = runCatching { runtime.pluginManager.installLxScriptFromUrl(u) }
                if (res.isSuccess) okCount++ else failCount++
            }
            if (okCount > 0 && failCount == 0 && clearInputOnSuccess) lxUrlsText = ""
            runtime.showToast(
                if (failCount == 0) "已导入 $okCount 个洛雪音源"
                else "导入完成：成功 $okCount，失败 $failCount（详情见运行日志）"
            )
            busy = false
        }
    }

    val backupExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val json = runtime.exportBackupJson()
            context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                ?: throw IllegalStateException("无法写入文件")
            runtime.showToast("已导出备份 JSON 文件")
        }.onFailure { runtime.showToast("导出失败：${it.message}") }
    }

    val backupImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: throw IllegalStateException("无法读取文件")
            val msg = runtime.importBackupJson(raw)
            runtime.showToast(msg)
        }.onFailure { runtime.showToast("导入失败：${it.message}") }
    }

    val pluginFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            runCatching {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("无法读取文件")
                val rec = runtime.pluginManager.installPluginFromBytes(bytes, sourceUrl = uri.toString())
                runtime.showToast("已安装插件：${rec.manifest.name}")
            }.onFailure {
                runtime.pluginManager.log("import", "error", "导入插件失败 ($uri)：${it.message}")
                runtime.showToast("导入插件失败：${it.message}")
            }
            busy = false
        }
    }

    val lxFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            runCatching {
                val text = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: throw IllegalStateException("无法读取脚本")
                val rec = runtime.pluginManager.installLxScript(text, sourceUrl = uri.toString())
                runtime.showToast("已导入洛雪音源：${rec.name}")
            }.onFailure {
                runtime.pluginManager.log("import", "error", "导入洛雪脚本失败 ($uri)：${it.message}")
                runtime.showToast("导入洛雪脚本失败：${it.message}")
            }
            busy = false
        }
    }

    BackHandler(enabled = showLogs || showLxPasteDialog || activeMenu != "root") {
        when {
            showLxPasteDialog -> showLxPasteDialog = false
            showLogs -> showLogs = false
            else -> setMenu("root")
        }
    }

    val installedPlugins = remember(pluginVersion) { runtime.pluginManager.getInstalledPlugins() }
    val lxScripts = remember(pluginVersion) { runtime.pluginManager.getLxScripts() }
    val runningPlugins = remember(pluginVersion) { runtime.pluginManager.getRunningPluginCount() }
    val runningLx = remember(pluginVersion) { runtime.pluginManager.getRunningLxCount() }
    val activePlatforms = remember(pluginVersion, priorityOrder) { runtime.pluginManager.getEnabledPlatforms() }
    val downloadMb = downloads.sumOf { it.sizeBytes } / (1024f * 1024f)

    Box(modifier = Modifier.fillMaxSize().background(palette.canvasBg)) {
        // 底层：设置主页（1:1 对齐鸿蒙截图 1 的 5 张大卡片）
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            Text(
                "设置与插件",
                color = palette.textPrimary,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)
            )
            Text(
                "运行状态：已激活 ${activePlatforms.size} 个平台（登录 ${accounts.size} · 离线 ${downloads.size} 首）",
                color = palette.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 2.dp)
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 14.dp, bottom = (bottomInsetDp + 120).dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!lastCrashReport.isNullOrBlank()) {
                    item {
                        SettingsSectionCard("检测到上次闪退报告") {
                            Text("卓易通等环境无法直接读取 logcat，已自动保存完整崩溃堆栈。", color = palette.danger, fontSize = 12.sp)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        copyToClipboard("Coda Crash", lastCrashReport.orEmpty())
                                        runtime.showToast("已复制完整闪退堆栈")
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = palette.danger, contentColor = Color.White),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) { Text("一键复制堆栈", fontSize = 12.sp) }
                                Button(
                                    onClick = {
                                        CrashReporter.clearLastCrash(context)
                                        lastCrashReport = null
                                        runtime.showToast("已清除闪退报告")
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated, contentColor = palette.textPrimary),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) { Text("清除", fontSize = 12.sp) }
                            }
                        }
                    }
                }
                item {
                    SettingsMenuCard(Icons.Rounded.MusicNote, "播放与外观", "${themeId.displayName} · ${playerUi.desiredQuality.label} · 淡入${fadeDurationMs / 1000}s") {
                        setMenu("playback")
                    }
                }
                item {
                    SettingsMenuCard(Icons.Rounded.SwapVert, "音源匹配优先级与导航顺序", "${activePlatforms.size} 个可用源 · 自定义 6 项导航") {
                        setMenu("order")
                    }
                }
                item {
                    SettingsMenuCard(Icons.Rounded.Person, "平台账号管理", if (accounts.isEmpty()) "尚未登录平台账号" else "已登录 ${accounts.size} 个平台账号") {
                        setMenu("accounts")
                    }
                }
                item {
                    SettingsMenuCard(Icons.Rounded.Extension, "插件与自定义音源", "平台插件 $runningPlugins/${installedPlugins.size} 运行中 · 洛雪音源 $runningLx/${lxScripts.size} 运行中") {
                        setMenu("plugins")
                    }
                }
                item {
                    SettingsMenuCard(Icons.Rounded.Storage, "存储、备份与日志", "缓存 ${runtime.cacheManager.getCacheBytes() / (1024 * 1024)} MB / ${runtime.cacheManager.getMaxLimitMb()} MB · 离线 ${String.format("%.1f", downloadMb)} MB") {
                        setMenu("storage")
                    }
                }
                item {
                    Text(
                        "Coda Music for Android · v${BuildConfig.VERSION_NAME} · AGPL-3.0",
                        color = palette.textMuted,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 12.dp, start = 4.dp)
                    )
                }
            }
        }

        // 上层：100% 不透明设置二级页
        AnimatedVisibility(
            visible = activeMenu != "root",
            enter = if (animEnabled) slideInHorizontally(tween(220)) { it } else slideInHorizontally(tween(0)) { 0 },
            exit = if (animEnabled) slideOutHorizontally(tween(200)) { it } else slideOutHorizontally(tween(0)) { 0 }
        ) {
            Column(modifier = Modifier.fillMaxSize().background(palette.canvasBg).then(noRippleConsumeModifier()).statusBarsPadding()) {
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(modifier = Modifier.clickable { setMenu("root") }.padding(end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, null, tint = palette.accent)
                        Text("设置", color = palette.accent, fontSize = 15.sp)
                    }
                    Text(
                        when (activeMenu) {
                            "playback" -> "播放与外观"
                            "order" -> "优先级与导航"
                            "accounts" -> "平台账号管理"
                            "plugins" -> "插件与自定义音源"
                            else -> "存储、备份与日志"
                        },
                        color = palette.textPrimary,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = (bottomInsetDp + 120).dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (activeMenu) {
                        "playback" -> {
                            item {
                                SettingsSectionCard("主题配色（含日间浅色）") {
                                    AppThemeId.entries.chunked(2).forEach { pair ->
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                                            pair.forEach { id ->
                                                ThemeSwatchCard(id, themeId == id, Modifier.weight(1f)) { runtime.setTheme(id) }
                                            }
                                        }
                                    }
                                }
                            }
                            item {
                                SettingsSectionCard("宽屏导航布局") {
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                        NavLayoutMode.entries.forEach { mode ->
                                            ChoiceChip(mode.label, layoutMode == mode, Modifier.weight(1f)) { runtime.setNavLayoutMode(mode) }
                                        }
                                    }
                                }
                            }
                            item {
                                SettingsSectionCard("偏好音质、音源模式与淡入淡出") {
                                    Text("音源解析模式", color = palette.textSecondary, fontSize = 12.sp)
                                    Spacer(Modifier.height(6.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        SourceSelectionMode.entries.forEach { mode ->
                                            ChoiceChip(mode.label, sourceMode == mode, Modifier.weight(1f)) { runtime.setSourceMode(mode) }
                                        }
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    AudioQuality.entries.chunked(3).forEach { rowItems ->
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                                            rowItems.forEach { q ->
                                                ChoiceChip(q.label, playerUi.desiredQuality == q, Modifier.weight(1f)) { runtime.setDesiredQualityAndReload(q) }
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Text("切歌淡入淡出", color = palette.textSecondary, fontSize = 12.sp)
                                    Spacer(Modifier.height(6.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        listOf(0L to "关闭", 2000L to "2 秒", 4000L to "4 秒").forEach { (ms, lbl) ->
                                            ChoiceChip(lbl, fadeDurationMs == ms, Modifier.weight(1f)) { runtime.setFadeDurationMs(ms) }
                                        }
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Text("默认播放倍速：${playerUi.playbackSpeed}x", color = palette.textSecondary, fontSize = 12.sp)
                                    Spacer(Modifier.height(6.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                        listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { sp ->
                                            ChoiceChip("${sp}x", playerUi.playbackSpeed == sp, Modifier.weight(1f)) { runtime.player.setPlaybackSpeed(sp) }
                                        }
                                    }
                                }
                            }
                            item {
                                SettingsSectionCard("交互、动效与歌词") {
                                    SwitchRow("跟随系统深浅色", "浅色系统自动切至晴空浅白主题", followSystemTheme) { runtime.setFollowSystemTheme(it) }
                                    SwitchRow("动态流光背景", "播放页随封面颜色缓慢呼吸渐变", fluidBgEnabled) { runtime.setFluidBgEnabled(it) }
                                    SwitchRow("播放页底部音量条", "宽屏底控舱右侧显示音量滑块", showVolumeSlider) { runtime.setShowVolumeSlider(it) }
                                    SwitchRow("界面过渡动画", "控制二级页与播放页滑入滑出动效", animEnabled) { runtime.setTransitionAnimEnabled(it) }
                                    SwitchRow("黑胶唱片模式", "播放页使用旋转黑胶盘与唱臂", vinylEnabled) { runtime.setVinylModeEnabled(it) }
                                    SwitchRow("封面下方频谱波形", "播放页显示居中对称跳动频谱条", visualizerEnabled) { runtime.setVisualizerEnabled(it) }
                                    Spacer(Modifier.height(6.dp))
                                    Text("播放页歌词缩放：${(lyricFontScale * 100).roundToInt()}%", color = palette.textPrimary, fontSize = 13.sp)
                                    CodaProgressSlider(
                                        value = lyricFontScale,
                                        valueRange = 0.75f..1.45f,
                                        accentColor = palette.accent,
                                        onValueChange = { runtime.setLyricFontScale(it) },
                                        onValueChangeFinished = {},
                                        compact = true,
                                        trackColor = palette.hairlineStrong
                                    )
                                }
                            }
                        }

                        "order" -> {
                            item {
                                SettingsSectionCard("音源匹配优先级（按住右侧 ≡ 拖动排序）") {
                                    if (activePlatforms.isEmpty()) Text("暂无已激活平台", color = palette.textMuted, fontSize = 12.sp)
                                    else DraggableOrderColumn(
                                        items = activePlatforms,
                                        keyOf = { it.sourceId },
                                        labelOf = { "${it.displayName} (${it.sourceId})" },
                                        onMove = { from, to -> runtime.reorderPriority(from, to) },
                                        badgeOf = { idx, _ -> if (idx == 0) "首选" else null }
                                    )
                                }
                            }
                            item {
                                SettingsSectionCard("一级导航栏顺序（第 1 项为启动默认页）") {
                                    Row(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text("按住右侧 ≡ 拖动重排", color = palette.textSecondary, fontSize = 11.sp, modifier = Modifier.weight(1f))
                                        Text("恢复默认", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.clickable { runtime.resetNavTabOrder() })
                                    }
                                    DraggableOrderColumn(
                                        items = navOrder,
                                        keyOf = { it.name },
                                        labelOf = { it.label },
                                        onMove = { from, to -> runtime.reorderNavTab(from, to) },
                                        badgeOf = { idx, _ -> if (idx == 0) "启动页" else null }
                                    )
                                }
                            }
                        }

                        "accounts" -> {
                            item {
                                SettingsSectionCard("已激活平台登录管理") {
                                    Button(
                                        onClick = { runtime.openLoginModal() },
                                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentTextOn),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                                    ) { Text("+ 添加 / 登录账号（扫码 · 短信 · 网页）", fontSize = 13.sp) }
                                    val loginCapable = activePlatforms.filter { it.canLogin() }
                                    if (loginCapable.isEmpty()) Text("当前没有支持登录的平台插件", color = palette.textMuted, fontSize = 12.sp)
                                    else loginCapable.forEach { p ->
                                        val acc = accounts.firstOrNull { it.provider == p.sourceId }
                                        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                            CodaAsyncCover(acc?.avatarUrl, isCircle = true, modifier = Modifier.size(36.dp))
                                            Spacer(Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text("${p.displayName} (${platformDisplayLabel(p.sourceId)})", color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                                Text(
                                                    if (acc != null) "已登录：${acc.nickname}${if (acc.membershipName.isNotBlank()) " · ${acc.membershipName}" else ""}"
                                                    else "未登录",
                                                    color = if (acc != null) palette.success else palette.textMuted,
                                                    fontSize = 11.sp
                                                )
                                            }
                                            if (acc != null) {
                                                Text("退出", color = palette.danger, fontSize = 12.sp, modifier = Modifier.clickable { runtime.logoutPlatform(p.sourceId) }.padding(8.dp))
                                            } else {
                                                Text("登录", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { runtime.openLoginModal(p.sourceId) }.padding(8.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        "plugins" -> {
                            item {
                                SettingsSectionCard("导入 .codaplugin 插件") {
                                    Button(
                                        onClick = { pluginFilePicker.launch(arrayOf("*/*")) },
                                        enabled = !busy,
                                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentTextOn),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text("选择本地 .codaplugin 文件", fontSize = 13.sp) }
                                    Spacer(Modifier.height(10.dp))
                                    CodaInputBox(pluginUrl, { pluginUrl = it }, "或输入 .codaplugin 直链 URL")
                                    Button(
                                        onClick = {
                                            val u = pluginUrl.trim()
                                            if (u.isEmpty()) return@Button
                                            scope.launch {
                                                busy = true
                                                runCatching {
                                                    val rec = runtime.pluginManager.installPluginFromUrl(u)
                                                    runtime.showToast("已安装：${rec.manifest.name}")
                                                    pluginUrl = ""
                                                }.onFailure { runtime.showToast("安装失败：${it.message}") }
                                                busy = false
                                            }
                                        },
                                        enabled = !busy,
                                        colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated, contentColor = palette.accent),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                                    ) { Text("从直链下载安装", fontSize = 12.sp) }
                                }
                            }
                            item {
                                SettingsSectionCard("导入洛雪自定义音源 (.js)") {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        Button(
                                            onClick = { lxFilePicker.launch(arrayOf("*/*")) },
                                            enabled = !busy,
                                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentTextOn),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier.weight(1f)
                                        ) { Text("本地文件", fontSize = 12.sp) }
                                        Button(
                                            onClick = {
                                                val text = readClipboardText()
                                                if (text.isEmpty()) {
                                                    runtime.showToast("剪贴板为空")
                                                    return@Button
                                                }
                                                val urls = extractUrlsFromMultilineText(text)
                                                val nonEmptyLines = text.lines().count { it.isNotBlank() }
                                                if (urls.isNotEmpty() && urls.size == nonEmptyLines) importLxUrls(urls)
                                                else scope.launch {
                                                    busy = true
                                                    runCatching {
                                                        val rec = runtime.pluginManager.installLxScript(text)
                                                        runtime.showToast("已从剪贴板导入：${rec.name}")
                                                    }.onFailure { runtime.showToast("剪贴板导入失败：${it.message}") }
                                                    busy = false
                                                }
                                            },
                                            enabled = !busy,
                                            colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated, contentColor = palette.accent),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier.weight(1f)
                                        ) { Text("剪贴板导入", fontSize = 12.sp) }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Button(
                                        onClick = { showLxPasteDialog = true },
                                        enabled = !busy,
                                        colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated, contentColor = palette.textPrimary),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text("粘贴脚本源码导入", fontSize = 12.sp) }
                                    Spacer(Modifier.height(10.dp))
                                    CodaInputBox(lxUrlsText, { lxUrlsText = it }, "输入洛雪音源 .js 链接（支持粘贴多个，每行一个）", singleLine = false, minLines = 2, maxLines = 4)
                                    Button(
                                        onClick = { importLxUrls(extractUrlsFromMultilineText(lxUrlsText), clearInputOnSuccess = true) },
                                        enabled = !busy,
                                        colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated, contentColor = palette.accent),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                                    ) { Text("从 URL 批量导入", fontSize = 12.sp) }
                                }
                            }
                            item {
                                SettingsSectionCard("从插件源索引安装与检查更新") {
                                    CodaInputBox(indexUrl, { indexUrl = it }, "输入索引 JSON 地址")
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                                        Button(
                                            onClick = {
                                                val u = indexUrl.trim()
                                                if (u.isEmpty()) return@Button
                                                scope.launch {
                                                    busy = true
                                                    runCatching {
                                                        sourceItems = runtime.pluginManager.fetchPluginSourceIndex(u)
                                                        runtime.addPluginSource(u)
                                                        runtime.showToast("获取到 ${sourceItems.size} 个插件")
                                                    }.onFailure { runtime.showToast("拉取失败：${it.message}") }
                                                    busy = false
                                                }
                                            },
                                            enabled = !busy,
                                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentTextOn),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier.weight(1f)
                                        ) { Text(if (busy && installingUrls.isEmpty()) "处理中..." else "拉取源列表", fontSize = 12.sp) }
                                        Button(
                                            onClick = {
                                                if (savedSources.isEmpty()) {
                                                    runtime.showToast("请先添加至少一个插件源")
                                                    return@Button
                                                }
                                                scope.launch {
                                                    checkingUpdates = true
                                                    updateCandidates = runtime.pluginManager.checkPluginUpdates(savedSources)
                                                    runtime.showToast(if (updateCandidates.isEmpty()) "所有插件均为最新版本" else "发现 ${updateCandidates.size} 个可更新插件")
                                                    checkingUpdates = false
                                                }
                                            },
                                            enabled = !checkingUpdates && !busy,
                                            colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated, contentColor = palette.accent),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier.weight(1f)
                                        ) { Text(if (checkingUpdates) "检查中..." else "检查更新", fontSize = 12.sp) }
                                    }
                                    if (updateCandidates.isNotEmpty()) {
                                        Spacer(Modifier.height(8.dp))
                                        Text("可更新插件", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        updateCandidates.forEach { u ->
                                            Row(modifier = Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Text("${u.pluginName} (${u.currentVersion} → ${u.latestVersion})", color = palette.textPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                                Text("升级", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable(enabled = !busy) {
                                                    scope.launch {
                                                        busy = true
                                                        runCatching {
                                                            runtime.pluginManager.installPluginFromUrl(u.downloadUrl)
                                                            updateCandidates = updateCandidates.filterNot { it.pluginId == u.pluginId }
                                                            runtime.showToast("已更新 ${u.pluginName}")
                                                        }.onFailure { runtime.showToast("更新失败：${it.message}") }
                                                        busy = false
                                                    }
                                                }.padding(6.dp))
                                            }
                                        }
                                    }
                                    if (savedSources.isNotEmpty()) {
                                        Spacer(Modifier.height(10.dp))
                                        Text("已保存的插件源", color = palette.textSecondary, fontSize = 11.sp)
                                        savedSources.forEach { savedUrl ->
                                            Row(modifier = Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    savedUrl, color = palette.textPrimary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f).clickable(enabled = !busy) {
                                                        indexUrl = savedUrl
                                                        scope.launch {
                                                            busy = true
                                                            runCatching {
                                                                sourceItems = runtime.pluginManager.fetchPluginSourceIndex(savedUrl)
                                                                runtime.showToast("获取到 ${sourceItems.size} 个插件")
                                                            }.onFailure { runtime.showToast("拉取失败：${it.message}") }
                                                            busy = false
                                                        }
                                                    }.padding(vertical = 4.dp)
                                                )
                                                Text("删除", color = palette.danger, fontSize = 11.sp, modifier = Modifier.clickable(enabled = !busy) { runtime.removePluginSource(savedUrl) }.padding(horizontal = 8.dp, vertical = 4.dp))
                                            }
                                        }
                                    }
                                    if (sourceItems.isNotEmpty()) {
                                        val findInstalled: (PluginSourceIndexItem) -> InstalledPluginRecord? = { item ->
                                            installedPlugins.firstOrNull { it.manifest.id == item.id }
                                                ?: installedPlugins.firstOrNull {
                                                    item.name.isNotBlank() && it.manifest.name.equals(item.name, ignoreCase = true)
                                                }
                                        }
                                        val pendingItems = sourceItems.filter { item ->
                                            val inst = findInstalled(item)
                                            inst == null || isNewerVersion(inst.manifest.version, item.version)
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            Text("源内共 ${sourceItems.size} 个插件", color = palette.textSecondary, fontSize = 11.sp, modifier = Modifier.weight(1f))
                                            if (pendingItems.isNotEmpty() || batchInstalling) {
                                                Text(
                                                    if (batchInstalling) batchProgressText.ifBlank { "安装中..." } else "一键安装全部(${pendingItems.size})",
                                                    color = if (batchInstalling) palette.textMuted else palette.accent,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.clickable(enabled = !batchInstalling) {
                                                        scope.launch {
                                                            batchInstalling = true
                                                            var okCount = 0
                                                            var failCount = 0
                                                            val total = pendingItems.size
                                                            batchProgressText = "正在安装 0/$total..."
                                                            for ((idx, entry) in pendingItems.withIndex()) {
                                                                installingUrls = installingUrls + entry.url
                                                                batchProgressText = "正在安装 ${idx + 1}/$total..."
                                                                runCatching {
                                                                    runtime.pluginManager.installPluginFromUrl(entry.url)
                                                                }.onSuccess { okCount += 1 }.onFailure { failCount += 1 }
                                                                installingUrls = installingUrls - entry.url
                                                            }
                                                            batchInstalling = false
                                                            batchProgressText = ""
                                                            runtime.showToast("安装完成：成功 $okCount 个，失败 $failCount 个")
                                                        }
                                                    }.padding(horizontal = 6.dp, vertical = 4.dp)
                                                )
                                            }
                                        }
                                        sourceItems.forEach { item ->
                                            val inst = findInstalled(item)
                                            val hasUpdate = inst != null && isNewerVersion(inst.manifest.version, item.version)
                                            val isInstallingThis = item.url in installingUrls
                                            Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                        Text("${item.name} ${item.version}", color = palette.textPrimary, fontSize = 13.sp)
                                                        if (inst != null && !hasUpdate) {
                                                            Text(
                                                                "已安装 v${inst.manifest.version}",
                                                                color = androidx.compose.ui.graphics.Color(0xFF34C759),
                                                                fontSize = 10.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                modifier = Modifier
                                                                    .clip(RoundedCornerShape(8.dp))
                                                                    .background(androidx.compose.ui.graphics.Color(0x2234C759))
                                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                                            )
                                                        } else if (inst != null && hasUpdate) {
                                                            Text(
                                                                "可更新 v${inst.manifest.version}",
                                                                color = androidx.compose.ui.graphics.Color(0xFFFF9F0A),
                                                                fontSize = 10.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                modifier = Modifier
                                                                    .clip(RoundedCornerShape(8.dp))
                                                                    .background(androidx.compose.ui.graphics.Color(0x22FF9F0A))
                                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                                            )
                                                        }
                                                    }
                                                    Text(item.description, color = palette.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                                if (isInstallingThis) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.padding(horizontal = 12.dp).size(18.dp),
                                                        strokeWidth = 2.dp,
                                                        color = palette.accent
                                                    )
                                                } else if (inst != null && !hasUpdate) {
                                                    Text("已装", color = androidx.compose.ui.graphics.Color(0xFF34C759), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 8.dp))
                                                } else {
                                                    Text(
                                                        if (hasUpdate) "更新" else "安装",
                                                        color = if (hasUpdate) androidx.compose.ui.graphics.Color(0xFFFF9F0A) else palette.accent,
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.clickable {
                                                            if (item.url in installingUrls) return@clickable
                                                            scope.launch {
                                                                installingUrls = installingUrls + item.url
                                                                runCatching {
                                                                    val rec = runtime.pluginManager.installPluginFromUrl(item.url)
                                                                    runtime.showToast("已安装：${rec.manifest.name}")
                                                                }.onFailure { runtime.showToast("安装失败：${it.message}") }
                                                                installingUrls = installingUrls - item.url
                                                            }
                                                        }.padding(8.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            item {
                                SettingsSectionCard("已安装平台插件 ($runningPlugins/${installedPlugins.size} 运行中)") {
                                    if (installedPlugins.isEmpty()) Text("暂无已安装插件", color = palette.textMuted, fontSize = 12.sp)
                                    else installedPlugins.forEach { rec ->
                                        val st = runtime.pluginManager.getPluginStatus(rec)
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 5.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(palette.surfaceElevated)
                                                .border(0.5.dp, palette.hairline, RoundedCornerShape(12.dp))
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text("${rec.manifest.name} v${rec.manifest.version}", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                                    val srcText = if (st.activeSources.isNotEmpty()) st.activeSources.joinToString(" · ") else rec.manifest.sources.joinToString(" · ") { it.id }
                                                    Text("平台：$srcText", color = palette.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                                Switch(
                                                    checked = rec.enabled,
                                                    onCheckedChange = { on ->
                                                        scope.launch {
                                                            runCatching { runtime.pluginManager.setPluginEnabled(rec.manifest.id, on) }
                                                                .onFailure { runtime.showToast("操作失败：${it.message}") }
                                                        }
                                                    },
                                                    colors = SwitchDefaults.colors(checkedTrackColor = palette.accent, checkedThumbColor = Color.White)
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text("卸载", color = palette.danger, fontSize = 12.sp, modifier = Modifier.clickable { runtime.pluginManager.removePlugin(rec.manifest.id) }.padding(6.dp))
                                            }
                                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                RuntimeStatusBadge(st.state, customErrorLabel = "激活失败")
                                                Spacer(Modifier.weight(1f))
                                                if (st.state == RuntimeRunState.ERROR) {
                                                    Text(
                                                        "重试",
                                                        color = Color(0xFF64C7FF),
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(10.dp))
                                                            .background(Color(0xFF1B3444))
                                                            .clickable {
                                                                scope.launch {
                                                                    runCatching {
                                                                        runtime.pluginManager.reloadPlugin(rec.manifest.id)
                                                                        runtime.showToast("${rec.manifest.name} 已重新激活")
                                                                    }.onFailure { runtime.showToast("重试失败：${it.message}") }
                                                                }
                                                            }
                                                            .padding(horizontal = 10.dp, vertical = 3.dp)
                                                    )
                                                }
                                            }
                                            if (st.lastError.isNotBlank()) {
                                                Text("错误：${st.lastError}", color = Color(0xFFFF9F0A), fontSize = 11.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            }
                            item {
                                SettingsSectionCard("已导入洛雪音源 ($runningLx/${lxScripts.size} 运行中)") {
                                    if (lxScripts.isEmpty()) Text("暂无洛雪音源脚本", color = palette.textMuted, fontSize = 12.sp)
                                    else lxScripts.forEach { rec ->
                                        val st = runtime.pluginManager.getLxStatus(rec)
                                        val platSummary = formatLxPlatformsSummary(st.platforms)
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 5.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(palette.surfaceElevated)
                                                .border(0.5.dp, palette.hairline, RoundedCornerShape(12.dp))
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text("${rec.name} ${rec.version}".trim(), color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text(rec.author.ifBlank { "自定义音源" }, color = palette.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                                Switch(
                                                    checked = rec.enabled,
                                                    onCheckedChange = { on ->
                                                        scope.launch {
                                                            runCatching { runtime.pluginManager.setLxEnabled(rec.id, on) }
                                                                .onFailure { runtime.showToast("操作失败：${it.message}") }
                                                        }
                                                    },
                                                    colors = SwitchDefaults.colors(checkedTrackColor = palette.accent, checkedThumbColor = Color.White)
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text("删除", color = palette.danger, fontSize = 12.sp, modifier = Modifier.clickable { runtime.pluginManager.removeLxScript(rec.id) }.padding(6.dp))
                                            }
                                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                RuntimeStatusBadge(st.state, customErrorLabel = "初始化失败")
                                                if (st.lastResolveOk != null) {
                                                    val ok = st.lastResolveOk == true
                                                    Text(
                                                        if (ok) "最近取链成功" else "最近取链失败",
                                                        color = if (ok) Color(0xFF30D158) else Color(0xFFFF9F0A),
                                                        fontSize = 10.sp,
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(6.dp))
                                                            .background(if (ok) Color(0xFF173322) else Color(0xFF362A18))
                                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                                Spacer(Modifier.weight(1f))
                                                if (st.state == RuntimeRunState.ERROR) {
                                                    Text(
                                                        "重试",
                                                        color = Color(0xFF64C7FF),
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(10.dp))
                                                            .background(Color(0xFF1B3444))
                                                            .clickable {
                                                                scope.launch {
                                                                    runCatching {
                                                                        runtime.pluginManager.reloadLxScript(rec.id)
                                                                        runtime.showToast("${rec.name} 已重新初始化")
                                                                    }.onFailure { runtime.showToast("重试失败：${it.message}") }
                                                                }
                                                            }
                                                            .padding(horizontal = 10.dp, vertical = 3.dp)
                                                    )
                                                }
                                            }
                                            if (platSummary.isNotBlank()) {
                                                Text("支持平台：$platSummary", color = palette.textSecondary, fontSize = 11.sp)
                                            }
                                            if (st.lastError.isNotBlank()) {
                                                Text("错误：${st.lastError}", color = Color(0xFFFF9F0A), fontSize = 11.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                            } else if (st.lastResolveOk == false && st.lastResolveMessage.isNotBlank()) {
                                                Text("最近取链失败：${st.lastResolveMessage}", color = Color(0xFFFF9F0A), fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        else -> {
                            item {
                                SettingsSectionCard("边播边缓与离线空间") {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        listOf(200, 500, 1024).forEach { mb ->
                                            ChoiceChip(if (mb == 1024) "1 GB" else "$mb MB", runtime.cacheManager.getMaxLimitMb() == mb, Modifier.weight(1f)) {
                                                runtime.setCacheLimitMb(mb)
                                                runtime.showToast("已设置缓存上限 $mb MB")
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    Text(
                                        "播放缓存：${runtime.cacheManager.getCacheBytes() / (1024 * 1024)} MB · 离线下载：${downloads.size} 首（${String.format("%.1f", downloadMb)} MB）",
                                        color = palette.textSecondary,
                                        fontSize = 12.sp
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        Button(
                                            onClick = {
                                                runtime.cacheManager.clearAll()
                                                runtime.showToast("已清理播放缓存")
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated, contentColor = palette.textPrimary),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier.weight(1f)
                                        ) { Text("清理缓存", fontSize = 12.sp) }
                                        Button(
                                            onClick = { showLogs = true },
                                            colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated, contentColor = palette.accent),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier.weight(1f)
                                        ) { Text("查看运行日志", fontSize = 12.sp) }
                                    }
                                }
                            }
                            item {
                                SettingsSectionCard("数据备份与恢复") {
                                    Text("支持导出/恢复红心喜欢、本地歌单、听歌统计、屏蔽列表、插件源与导航顺序。", color = palette.textSecondary, fontSize = 12.sp)
                                    Spacer(Modifier.height(10.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        Button(
                                            onClick = {
                                                runCatching {
                                                    val json = runtime.exportBackupJson()
                                                    copyToClipboard("Coda Backup", json)
                                                    runtime.showToast("备份 JSON 已复制到剪贴板")
                                                }.onFailure { runtime.showToast("导出失败：${it.message}") }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentTextOn),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier.weight(1f)
                                        ) { Text("导出到剪贴板", fontSize = 12.sp) }
                                        Button(
                                            onClick = {
                                                val raw = readClipboardText()
                                                if (raw.isEmpty()) {
                                                    runtime.showToast("剪贴板为空")
                                                    return@Button
                                                }
                                                runCatching {
                                                    val msg = runtime.importBackupJson(raw)
                                                    runtime.showToast(msg)
                                                }.onFailure { runtime.showToast("恢复失败：${it.message}") }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated, contentColor = palette.textPrimary),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier.weight(1f)
                                        ) { Text("从剪贴板恢复", fontSize = 12.sp) }
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        Button(
                                            onClick = { backupExportLauncher.launch("coda-backup-${System.currentTimeMillis() / 1000}.json") },
                                            colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated, contentColor = palette.accent),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier.weight(1f)
                                        ) { Text("导出 JSON 文件", fontSize = 12.sp) }
                                        Button(
                                            onClick = { backupImportLauncher.launch(arrayOf("application/json", "*/*")) },
                                            colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated, contentColor = palette.textPrimary),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier.weight(1f)
                                        ) { Text("导入 JSON 文件", fontSize = 12.sp) }
                                    }
                                }
                            }
                            if (!lastCrashReport.isNullOrBlank()) {
                                item {
                                    SettingsSectionCard("上次闪退堆栈报告") {
                                        Text(lastCrashReport.orEmpty().take(1200), color = palette.danger, fontSize = 10.sp)
                                        Spacer(Modifier.height(8.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                onClick = {
                                                    copyToClipboard("Coda Crash", lastCrashReport.orEmpty())
                                                    runtime.showToast("已复制完整闪退堆栈")
                                                },
                                                colors = ButtonDefaults.buttonColors(containerColor = palette.danger, contentColor = Color.White),
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.weight(1f)
                                            ) { Text("复制完整堆栈", fontSize = 12.sp) }
                                            Button(
                                                onClick = {
                                                    CrashReporter.clearLastCrash(context)
                                                    lastCrashReport = null
                                                    runtime.showToast("已清除闪退报告")
                                                },
                                                colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated, contentColor = palette.textPrimary),
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.weight(1f)
                                            ) { Text("清除", fontSize = 12.sp) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item {
                        Text(
                            "Coda Music for Android · v${BuildConfig.VERSION_NAME} · AGPL-3.0",
                            color = palette.textMuted,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(top = 8.dp, start = 4.dp)
                        )
                    }
                }
            }
        }

        if (showLogs) {
            LogsModal(logs = logs, onClear = { runtime.pluginManager.clearLogs() }, onDismiss = { showLogs = false })
        }

        if (showLxPasteDialog) {
            CenteredModalContainer(title = "粘贴洛雪音源源码", onDismiss = { showLxPasteDialog = false }) {
                CodaInputBox(lxPasteCode, { lxPasteCode = it }, "粘贴完整的洛雪 .js 音源脚本源码...", singleLine = false, minLines = 6, maxLines = 12)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            val clip = readClipboardText()
                            if (clip.isEmpty()) runtime.showToast("剪贴板为空") else lxPasteCode = clip
                        },
                        enabled = !busy,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated, contentColor = palette.textPrimary),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text("填入剪贴板", fontSize = 12.sp) }
                    Button(
                        onClick = {
                            val code = lxPasteCode.trim()
                            if (code.isEmpty()) {
                                runtime.showToast("请先粘贴脚本源码")
                                return@Button
                            }
                            scope.launch {
                                busy = true
                                runCatching {
                                    val rec = runtime.pluginManager.installLxScript(code)
                                    runtime.showToast("已导入洛雪音源：${rec.name}")
                                    lxPasteCode = ""
                                    showLxPasteDialog = false
                                }.onFailure { runtime.showToast("导入失败：${it.message}") }
                                busy = false
                            }
                        },
                        enabled = !busy,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentTextOn),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text("确认导入", fontSize = 12.sp) }
                }
            }
        }
    }
}

@Composable
private fun SettingsMenuCard(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    val palette = LocalCodaPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(palette.surfaceBg)
            .border(0.6.dp, palette.hairline, RoundedCornerShape(16.dp))
            .clickable { onClick() }.padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(palette.accentSoft), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = palette.accent, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = palette.textSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = palette.textMuted)
    }
}

@Composable
private fun ThemeSwatchCard(id: AppThemeId, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val palette = LocalCodaPalette.current
    val target = paletteFor(id)
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) palette.accentSoft else palette.surfaceElevated)
            .border(if (selected) 1.dp else 0.5.dp, if (selected) palette.accentBorder else palette.hairline, RoundedCornerShape(14.dp))
            .clickable { onClick() }.padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Box(modifier = Modifier.size(22.dp).clip(CircleShape).background(target.canvasBg).border(1.5.dp, target.accent, CircleShape), contentAlignment = Alignment.Center) {
            Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(target.accent))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(id.displayName, color = if (selected) palette.accent else palette.textPrimary, fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
            Text(id.description, color = palette.textMuted, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SettingsSectionCard(title: String, content: @Composable () -> Unit) {
    val palette = LocalCodaPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(palette.surfaceBg)
            .border(0.6.dp, palette.hairline, RoundedCornerShape(18.dp)).padding(16.dp)
    ) {
        Text(title, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun ChoiceChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val palette = LocalCodaPalette.current
    Box(
        modifier = modifier
            .height(34.dp).clip(RoundedCornerShape(17.dp))
            .background(if (selected) palette.accentSoft else palette.surfaceElevated)
            .border(0.8.dp, if (selected) palette.accentBorder else palette.hairline, RoundedCornerShape(17.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (selected) palette.accent else palette.textSecondary, fontSize = 12.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
    }
}

@Composable
private fun RuntimeStatusBadge(state: RuntimeRunState, customErrorLabel: String = "初始化失败") {
    val (label, fg, bg) = when (state) {
        RuntimeRunState.RUNNING -> Triple("运行中", Color(0xFF30D158), Color(0xFF173322))
        RuntimeRunState.INITIALIZING -> Triple("初始化中", Color(0xFF64C7FF), Color(0xFF1B3444))
        RuntimeRunState.ERROR -> Triple(customErrorLabel, Color(0xFFFF6961), Color(0xFF4D1D22))
        RuntimeRunState.DISABLED -> Triple("已停用", Color(0xFF8E8E93), Color(0xFF262630))
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(modifier = Modifier.size(5.dp).clip(CircleShape).background(fg))
        Text(label, color = fg, fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val palette = LocalCodaPalette.current
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = palette.textSecondary, fontSize = 11.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, colors = SwitchDefaults.colors(checkedTrackColor = palette.accent, checkedThumbColor = Color.White))
    }
}
