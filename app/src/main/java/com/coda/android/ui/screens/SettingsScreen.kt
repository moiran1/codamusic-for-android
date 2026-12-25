package com.coda.android.ui.screens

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
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import com.coda.android.core.model.NavLayoutMode
import com.coda.android.core.plugins.PluginSourceIndexItem
import com.coda.android.core.plugins.extractUrlsFromMultilineText
import com.coda.android.ui.components.CenteredModalContainer
import com.coda.android.ui.components.CodaInputBox
import com.coda.android.ui.components.LogsModal
import com.coda.android.ui.theme.LocalCodaPalette
import com.coda.android.ui.theme.paletteFor
import kotlinx.coroutines.launch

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
    val layoutMode by runtime.navLayoutMode.collectAsState()
    val animEnabled by runtime.transitionAnimEnabled.collectAsState()
    val vinylEnabled by runtime.vinylModeEnabled.collectAsState()
    val playerUi by runtime.player.uiState.collectAsState()
    val pluginVersion by runtime.pluginManager.version.collectAsState()
    val logs by runtime.pluginManager.logs.collectAsState()
    val navOrder by runtime.navTabOrder.collectAsState()
    val savedSources by runtime.pluginSources.collectAsState()

    var activeMenu by remember { mutableStateOf("root") }
    var showLogs by remember { mutableStateOf(false) }
    var indexUrl by remember { mutableStateOf("") }
    var pluginUrl by remember { mutableStateOf("") }
    var lxUrlsText by remember { mutableStateOf("") }
    var showLxPasteDialog by remember { mutableStateOf(false) }
    var lxPasteCode by remember { mutableStateOf("") }
    var sourceItems by remember { mutableStateOf<List<PluginSourceIndexItem>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var installingUrl by remember { mutableStateOf("") }

    fun readClipboardText(): String {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return ""
        val clip = cm.primaryClip ?: return ""
        if (clip.itemCount <= 0) return ""
        return clip.getItemAt(0).coerceToText(context)?.toString()?.trim().orEmpty()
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
            if (okCount > 0 && failCount == 0 && clearInputOnSuccess) {
                lxUrlsText = ""
            }
            runtime.showToast(
                if (failCount == 0) "已导入 $okCount 个洛雪音源"
                else "导入完成：成功 $okCount，失败 $failCount（详情见运行日志）"
            )
            busy = false
        }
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
    val activePlatforms = remember(pluginVersion) { runtime.pluginManager.getEnabledPlatforms() }

    Box(modifier = Modifier.fillMaxSize().background(palette.canvasBg)) {
        // 底层：设置主页常驻（1:1 对齐鸿蒙截图 1）
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            Text(
                "设置与插件",
                color = palette.textPrimary,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)
            )
            Text(
                "运行状态：已激活 ${activePlatforms.size} 个平台 · 插件 ${installedPlugins.size} · 洛雪音源 ${lxScripts.size}",
                color = palette.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 2.dp)
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 14.dp, bottom = (bottomInsetDp + 120).dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    SettingsMenuCard(Icons.Rounded.MusicNote, "播放与外观", "${themeId.displayName} · ${playerUi.desiredQuality.label} · ${layoutMode.label}") {
                        setMenu("playback")
                    }
                }
                item {
                    SettingsMenuCard(Icons.Rounded.SwapVert, "导航顺序与音源优先级", "自定义 6 项一级导航顺序") {
                        setMenu("order")
                    }
                }
                item {
                    SettingsMenuCard(Icons.Rounded.Extension, "插件与自定义音源", "平台插件 ${installedPlugins.size} 个 · 洛雪音源 ${lxScripts.size} 个") {
                        setMenu("plugins")
                    }
                }
                item {
                    SettingsMenuCard(Icons.Rounded.Storage, "存储缓存与日志", "真·边播边缓 ${runtime.cacheManager.getCacheBytes() / (1024 * 1024)} MB / ${runtime.cacheManager.getMaxLimitMb()} MB") {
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
            Column(modifier = Modifier.fillMaxSize().background(palette.canvasBg).statusBarsPadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.clickable { setMenu("root") }.padding(end = 8.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, null, tint = palette.accent)
                        Text("设置", color = palette.accent, fontSize = 15.sp)
                    }
                    Text(
                        when (activeMenu) {
                            "playback" -> "播放与外观"
                            "order" -> "导航顺序"
                            "plugins" -> "插件与自定义音源"
                            else -> "存储缓存与日志"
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
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                                        ) {
                                            pair.forEach { id ->
                                                ThemeSwatchCard(
                                                    id = id,
                                                    selected = themeId == id,
                                                    modifier = Modifier.weight(1f)
                                                ) { runtime.setTheme(id) }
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
                                SettingsSectionCard("偏好音质") {
                                    AudioQuality.entries.chunked(3).forEach { rowItems ->
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                                            rowItems.forEach { q ->
                                                ChoiceChip(q.label, playerUi.desiredQuality == q, Modifier.weight(1f)) { runtime.setDesiredQuality(q) }
                                            }
                                        }
                                    }
                                }
                            }
                            item {
                                SettingsSectionCard("交互与动效") {
                                    SwitchRow("界面过渡动画", "控制二级页与播放页滑入滑出动效", animEnabled) { runtime.setTransitionAnimEnabled(it) }
                                    SwitchRow("黑胶唱片模式", "播放页使用旋转黑胶盘与唱臂", vinylEnabled) { runtime.setVinylModeEnabled(it) }
                                }
                            }
                        }

                        "order" -> {
                            item {
                                SettingsSectionCard("一级导航栏顺序") {
                                    navOrder.forEachIndexed { idx, id ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("${idx + 1}. ${id.label}", color = palette.textPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                            Text(
                                                "上移",
                                                color = if (idx > 0) palette.accent else palette.textMuted,
                                                fontSize = 12.sp,
                                                modifier = Modifier.clickable(enabled = idx > 0) { runtime.moveTab(idx, -1) }.padding(8.dp)
                                            )
                                            Text(
                                                "下移",
                                                color = if (idx < navOrder.lastIndex) palette.accent else palette.textMuted,
                                                fontSize = 12.sp,
                                                modifier = Modifier.clickable(enabled = idx < navOrder.lastIndex) { runtime.moveTab(idx, 1) }.padding(8.dp)
                                            )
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
                                    CodaInputBox(
                                        value = pluginUrl,
                                        onValueChange = { pluginUrl = it },
                                        placeholder = "或输入 .codaplugin 直链 URL"
                                    )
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
                                                if (urls.isNotEmpty() && urls.size == nonEmptyLines) {
                                                    importLxUrls(urls)
                                                } else {
                                                    scope.launch {
                                                        busy = true
                                                        runCatching {
                                                            val rec = runtime.pluginManager.installLxScript(text)
                                                            runtime.showToast("已从剪贴板导入：${rec.name}")
                                                        }.onFailure { runtime.showToast("剪贴板导入失败：${it.message}") }
                                                        busy = false
                                                    }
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
                                    CodaInputBox(
                                        value = lxUrlsText,
                                        onValueChange = { lxUrlsText = it },
                                        placeholder = "输入洛雪音源 .js 链接（支持粘贴多个，每行一个）",
                                        singleLine = false,
                                        minLines = 2,
                                        maxLines = 4
                                    )
                                    Button(
                                        onClick = { importLxUrls(extractUrlsFromMultilineText(lxUrlsText), clearInputOnSuccess = true) },
                                        enabled = !busy,
                                        colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated, contentColor = palette.accent),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                                    ) { Text("从 URL 批量导入", fontSize = 12.sp) }
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        "卓易通/鸿蒙用户若文件选择器看不到 .js，可直接用「剪贴板导入」「粘贴源码」或从文件管理分享到 Coda。",
                                        color = palette.textMuted,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                            item {
                                SettingsSectionCard("从插件源索引安装") {
                                    CodaInputBox(
                                        value = indexUrl,
                                        onValueChange = { indexUrl = it },
                                        placeholder = "输入索引 JSON 地址"
                                    )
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
                                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                                    ) { Text(if (busy && installingUrl.isEmpty()) "处理中..." else "拉取源列表", fontSize = 12.sp) }
                                    if (savedSources.isNotEmpty()) {
                                        Spacer(Modifier.height(10.dp))
                                        Text("已保存的插件源", color = palette.textSecondary, fontSize = 11.sp)
                                        savedSources.forEach { savedUrl ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    savedUrl,
                                                    color = palette.textPrimary,
                                                    fontSize = 11.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clickable(enabled = !busy) {
                                                            indexUrl = savedUrl
                                                            scope.launch {
                                                                busy = true
                                                                runCatching {
                                                                    sourceItems = runtime.pluginManager.fetchPluginSourceIndex(savedUrl)
                                                                    runtime.showToast("获取到 ${sourceItems.size} 个插件")
                                                                }.onFailure { runtime.showToast("拉取失败：${it.message}") }
                                                                busy = false
                                                            }
                                                        }
                                                        .padding(vertical = 4.dp)
                                                )
                                                Text(
                                                    "删除",
                                                    color = palette.danger,
                                                    fontSize = 11.sp,
                                                    modifier = Modifier
                                                        .clickable(enabled = !busy) { runtime.removePluginSource(savedUrl) }
                                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                                )
                                            }
                                        }
                                    }
                                    sourceItems.forEach { item ->
                                        val isInstallingThis = installingUrl == item.url
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text("${item.name} ${item.version}", color = palette.textPrimary, fontSize = 13.sp)
                                                Text(item.description, color = palette.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            Text(
                                                if (isInstallingThis) "安装中..." else "安装",
                                                color = if (busy) palette.textMuted else palette.accent,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                modifier = Modifier.clickable(enabled = !busy) {
                                                    scope.launch {
                                                        busy = true
                                                        installingUrl = item.url
                                                        runCatching {
                                                            val rec = runtime.pluginManager.installPluginFromUrl(item.url)
                                                            runtime.showToast("已安装：${rec.manifest.name}")
                                                        }.onFailure { runtime.showToast("安装失败：${it.message}") }
                                                        installingUrl = ""
                                                        busy = false
                                                    }
                                                }.padding(8.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            item {
                                SettingsSectionCard("已安装平台插件 (${installedPlugins.size})") {
                                    if (installedPlugins.isEmpty()) Text("暂无已安装插件", color = palette.textMuted, fontSize = 12.sp)
                                    else installedPlugins.forEach { rec ->
                                        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text("${rec.manifest.name} v${rec.manifest.version}", color = palette.textPrimary, fontSize = 13.sp)
                                                Text("平台：${rec.manifest.sources.joinToString { it.id }}", color = palette.textSecondary, fontSize = 11.sp)
                                            }
                                            Text(
                                                "卸载",
                                                color = palette.danger,
                                                fontSize = 12.sp,
                                                modifier = Modifier.clickable { runtime.pluginManager.removePlugin(rec.manifest.id) }.padding(6.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            item {
                                SettingsSectionCard("已导入洛雪音源 (${lxScripts.size})") {
                                    if (lxScripts.isEmpty()) Text("暂无洛雪音源脚本", color = palette.textMuted, fontSize = 12.sp)
                                    else lxScripts.forEach { rec ->
                                        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text("${rec.name} ${rec.version}", color = palette.textPrimary, fontSize = 13.sp)
                                                Text(rec.author.ifBlank { "自定义音源" }, color = palette.textSecondary, fontSize = 11.sp)
                                            }
                                            Text(
                                                "删除",
                                                color = palette.danger,
                                                fontSize = 12.sp,
                                                modifier = Modifier.clickable { runtime.pluginManager.removeLxScript(rec.id) }.padding(6.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        else -> {
                            item {
                                SettingsSectionCard("边播边缓上限（Media3 SimpleCache）") {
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
                                        "当前已用：${runtime.cacheManager.getCacheBytes() / (1024 * 1024)} MB（同一条流边播边缓，零双倍流量）",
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
            LogsModal(
                logs = logs,
                onClear = { runtime.pluginManager.clearLogs() },
                onDismiss = { showLogs = false }
            )
        }

        if (showLxPasteDialog) {
            CenteredModalContainer(
                title = "粘贴洛雪音源源码",
                onDismiss = { showLxPasteDialog = false }
            ) {
                CodaInputBox(
                    value = lxPasteCode,
                    onValueChange = { lxPasteCode = it },
                    placeholder = "粘贴完整的洛雪 .js 音源脚本源码...",
                    singleLine = false,
                    minLines = 6,
                    maxLines = 12
                )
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
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(palette.surfaceBg)
            .border(0.6.dp, palette.hairline, RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(palette.accentSoft),
            contentAlignment = Alignment.Center
        ) {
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
private fun ThemeSwatchCard(
    id: AppThemeId,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalCodaPalette.current
    val target = paletteFor(id)
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) palette.accentSoft else palette.surfaceElevated)
            .border(if (selected) 1.dp else 0.5.dp, if (selected) palette.accentBorder else palette.hairline, RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(target.canvasBg)
                .border(1.5.dp, target.accent, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(target.accent))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                id.displayName,
                color = if (selected) palette.accent else palette.textPrimary,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
            Text(
                id.description,
                color = palette.textMuted,
                fontSize = 9.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SettingsSectionCard(title: String, content: @Composable () -> Unit) {
    val palette = LocalCodaPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(palette.surfaceBg)
            .border(0.6.dp, palette.hairline, RoundedCornerShape(18.dp))
            .padding(16.dp)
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
            .height(34.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(if (selected) palette.accentSoft else palette.surfaceElevated)
            .border(0.8.dp, if (selected) palette.accentBorder else palette.hairline, RoundedCornerShape(17.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (selected) palette.accent else palette.textSecondary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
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
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedTrackColor = palette.accent, checkedThumbColor = Color.White)
        )
    }
}
