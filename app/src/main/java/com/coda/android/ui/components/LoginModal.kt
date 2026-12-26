package com.coda.android.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coda.android.AppRuntime
import com.coda.android.core.model.AccountRecord
import com.coda.android.core.plugins.QrChannelInfo
import com.coda.android.core.plugins.ScriptPlatform
import com.coda.android.ui.theme.LocalCodaPalette
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * 1:1 复刻鸿蒙 `LoginSheet.ets`：
 * 统一账号登录弹窗，支持「扫码登录（Base64 / ZXing 本地渲染 + 多频道 + 2.5s 自动轮询）」「短信登录」「网页登录」。
 */
@Composable
fun LoginModal(
    runtime: AppRuntime,
    initialProvider: String? = null,
    onDismiss: () -> Unit
) {
    val palette = LocalCodaPalette.current
    val scope = rememberCoroutineScope()
    val pluginVersion by runtime.pluginManager.version.collectAsState()

    val authPlatforms = remember(pluginVersion) {
        runtime.pluginManager.getEnabledPlatforms().filter { it.canLogin() }
    }
    var selectedIdx by remember(authPlatforms, initialProvider) {
        val i = if (!initialProvider.isNullOrBlank()) authPlatforms.indexOfFirst { it.sourceId == initialProvider } else 0
        mutableIntStateOf(if (i >= 0) i else 0)
    }
    val currentPlatform = authPlatforms.getOrNull(selectedIdx)

    var modeIndex by remember { mutableIntStateOf(0) } // 0: 扫码, 1: 短信, 2: 网页
    var selectedChannelIdx by remember { mutableIntStateOf(0) }
    var statusText by remember { mutableStateOf("请选择登录方式") }
    var qrKey by remember { mutableStateOf("") }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var phone by remember { mutableStateOf("") }
    var countryCode by remember { mutableStateOf("86") }
    var smsCode by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var pollJob by remember { mutableStateOf<Job?>(null) }

    val supportsQr = currentPlatform?.hasMember("auth@1", "createQr") == true
    val supportsSms = currentPlatform?.let { it.hasMember("auth@1", "sendSmsCode") && it.hasMember("auth@1", "smsLogin") } == true
    val supportsWeb = currentPlatform?.let { it.hasMember("auth@1", "webLogin") || it.hasMember("auth@1", "login") } == true
    val qrChannels: List<QrChannelInfo> = remember(currentPlatform) { currentPlatform?.getQrChannels().orEmpty() }

    fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    LaunchedEffect(currentPlatform) {
        stopPolling()
        qrKey = ""
        qrBitmap = null
        selectedChannelIdx = 0
        if (currentPlatform == null) {
            statusText = "当前没有支持登录的已启用平台插件"
            return@LaunchedEffect
        }
        modeIndex = when {
            supportsQr -> 0
            supportsSms -> 1
            else -> 2
        }
        statusText = when {
            supportsQr -> qrChannels.firstOrNull()?.prompt?.ifBlank { null } ?: "点击获取 ${currentPlatform.displayName} 登录二维码"
            supportsSms -> "请输入手机号进行 ${currentPlatform.displayName} 短信登录"
            supportsWeb -> "点击下方按钮打开 ${currentPlatform.displayName} 网页登录"
            else -> "该平台暂未提供可用登录方式"
        }
    }

    DisposableEffect(Unit) {
        onDispose { stopPolling() }
    }

    fun decodeOrGenerateQr(imageBase64: String, qrUrl: String): Bitmap? {
        if (imageBase64.isNotBlank()) {
            val cleaned = imageBase64.substringAfter("base64,", imageBase64).trim()
            runCatching {
                val bytes = Base64.decode(cleaned, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }.getOrNull()?.let { return it }
        }
        if (qrUrl.isNotBlank()) {
            return runCatching {
                val matrix = QRCodeWriter().encode(qrUrl, BarcodeFormat.QR_CODE, 480, 480)
                val bmp = Bitmap.createBitmap(480, 480, Bitmap.Config.ARGB_8888)
                for (x in 0 until 480) {
                    for (y in 0 until 480) {
                        bmp.setPixel(x, y, if (matrix.get(x, y)) AndroidColor.BLACK else AndroidColor.WHITE)
                    }
                }
                bmp
            }.getOrNull()
        }
        return null
    }

    suspend fun saveSession(platform: ScriptPlatform, creds: Map<String, String>, fallbackName: String?) {
        var userId = fallbackName.orEmpty().ifBlank { "user" }
        var nickname = fallbackName.orEmpty().ifBlank { platform.displayName }
        var avatarUrl = ""
        var membershipName = ""
        var isMember = false
        runCatching { platform.getProfile(creds) }.getOrNull()?.let { prof ->
            if (prof.userId.isNotBlank()) userId = prof.userId
            if (!prof.nickname.isNullOrBlank()) nickname = prof.nickname
            avatarUrl = prof.avatarUrl.orEmpty()
        }
        runCatching { platform.getMembership(creds) }.getOrNull()?.let { m ->
            membershipName = m.name
            isMember = m.isMember
            m.profile?.let { mp ->
                if (!mp.nickname.isNullOrBlank()) nickname = mp.nickname
                if (!mp.avatarUrl.isNullOrBlank()) avatarUrl = mp.avatarUrl
            }
        }
        val credsJson = JSONObject().apply { creds.forEach { (k, v) -> put(k, v) } }.toString()
        runtime.saveAccount(
            AccountRecord(
                provider = platform.sourceId,
                nickname = nickname,
                avatarUrl = avatarUrl,
                userId = userId,
                credentialsJson = credsJson,
                membershipName = membershipName,
                isMember = isMember,
                updatedAt = System.currentTimeMillis()
            )
        )
        runCatching { platform.restoreSession(creds) }
        runtime.showToast("登录成功：$nickname")
        stopPolling()
        onDismiss()
    }

    fun startQr() {
        val p = currentPlatform ?: return
        stopPolling()
        busy = true
        statusText = "正在生成二维码..."
        scope.launch {
            runCatching {
                val ch = qrChannels.getOrNull(selectedChannelIdx)?.id
                val qr = p.createQr(ch)
                qrKey = qr.key
                qrBitmap = decodeOrGenerateQr(qr.imageBase64, qr.url)
                statusText = qr.prompt.ifBlank { "请使用对应 App 扫码确认登录" }
                pollJob = scope.launch {
                    var consecutiveErrors = 0
                    while (qrKey.isNotBlank()) {
                        delay(2500L)
                        runCatching { p.checkLogin(qrKey) }.onSuccess { check ->
                            val st = check.status.lowercase()
                            when (st) {
                                "confirmed", "authorized", "success" -> if (!check.credentials.isNullOrEmpty()) {
                                    stopPolling()
                                    statusText = "登录已确认，正在保存账号..."
                                    saveSession(p, check.credentials, check.nickname)
                                }
                                "scanned" -> {
                                    consecutiveErrors = 0
                                    statusText = "已扫码，请在手机上点击确认"
                                }
                                "waiting" -> {
                                    consecutiveErrors = 0
                                }
                                "expired" -> {
                                    stopPolling()
                                    statusText = "二维码已过期，请重新生成"
                                }
                                else -> {
                                    consecutiveErrors += 1
                                    if (consecutiveErrors >= 15) {
                                        stopPolling()
                                        statusText = check.message ?: "轮询失败次数过多，请重新生成"
                                    }
                                }
                            }
                        }.onFailure {
                            consecutiveErrors += 1
                            if (consecutiveErrors >= 15) {
                                stopPolling()
                                statusText = "网络异常，请刷新二维码重试"
                            }
                        }
                    }
                }
            }.onFailure { e ->
                statusText = e.message ?: "获取二维码失败"
            }
            busy = false
        }
    }

    CenteredModalContainer(
        title = "登录平台账号",
        onDismiss = {
            stopPolling()
            onDismiss()
        }
    ) {
        if (authPlatforms.isEmpty()) {
            Text(
                "当前没有支持登录的已启用平台插件，请先前往「设置 → 插件与自定义音源」安装启用。",
                color = palette.textSecondary,
                fontSize = 13.sp,
                modifier = Modifier.padding(vertical = 12.dp)
            )
        } else {
            // 平台选择条
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                authPlatforms.forEachIndexed { idx, p ->
                    val active = idx == selectedIdx
                    Text(
                        p.displayName,
                        color = if (active) palette.accentTextOn else palette.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (active) palette.accent else palette.surfaceElevated)
                            .clickable { selectedIdx = idx }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            // 登录方式 Tab
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (supportsQr) ModeChip("扫码登录", modeIndex == 0, Modifier.weight(1f)) { modeIndex = 0 }
                if (supportsSms) ModeChip("短信登录", modeIndex == 1, Modifier.weight(1f)) { modeIndex = 1 }
                if (supportsWeb) ModeChip("网页登录", modeIndex == 2, Modifier.weight(1f)) { modeIndex = 2 }
            }

            when (modeIndex) {
                0 -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (qrChannels.size > 1) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                qrChannels.forEachIndexed { idx, ch ->
                                    val active = idx == selectedChannelIdx
                                    Text(
                                        ch.name,
                                        color = if (active) palette.accent else palette.textSecondary,
                                        fontSize = 11.sp,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (active) palette.accentSoft else palette.surfaceElevated)
                                            .border(0.6.dp, if (active) palette.accentBorder else palette.hairline, RoundedCornerShape(10.dp))
                                            .clickable { selectedChannelIdx = idx }
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(196.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White)
                                .border(1.dp, palette.hairlineStrong, RoundedCornerShape(16.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            when {
                                busy && qrBitmap == null -> CircularProgressIndicator(color = palette.accent)
                                qrBitmap != null -> Image(
                                    bitmap = qrBitmap!!.asImageBitmap(),
                                    contentDescription = "登录二维码",
                                    modifier = Modifier.size(180.dp)
                                )
                                else -> Text("点击下方生成二维码", color = Color(0xFF5A5A6B), fontSize = 12.sp)
                            }
                        }
                        Text(statusText, color = palette.textSecondary, fontSize = 12.sp, textAlign = TextAlign.Center)
                        Button(
                            onClick = { startQr() },
                            enabled = !busy,
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentTextOn),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (qrBitmap == null) "获取登录二维码" else "刷新二维码", fontSize = 13.sp) }
                    }
                }
                1 -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CodaInputBox(countryCode, { countryCode = it }, "区号", modifier = Modifier.width(72.dp))
                            CodaInputBox(phone, { phone = it }, "输入手机号", modifier = Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            CodaInputBox(smsCode, { smsCode = it }, "短信验证码", modifier = Modifier.weight(1f))
                            Button(
                                onClick = {
                                    val p = currentPlatform ?: return@Button
                                    busy = true
                                    scope.launch {
                                        runCatching { p.sendSmsCode(phone.trim(), countryCode.trim()) }
                                            .onSuccess { statusText = "验证码已发送，请查收" }
                                            .onFailure { statusText = it.message ?: "发送失败" }
                                        busy = false
                                    }
                                },
                                enabled = !busy && phone.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated, contentColor = palette.accent),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.height(44.dp)
                            ) { Text("发送", fontSize = 12.sp) }
                        }
                        Text(statusText, color = palette.textSecondary, fontSize = 12.sp)
                        Button(
                            onClick = {
                                val p = currentPlatform ?: return@Button
                                busy = true
                                scope.launch {
                                    runCatching {
                                        val res = p.smsLogin(phone.trim(), countryCode.trim(), smsCode.trim())
                                        saveSession(p, res.credentials, res.nickname)
                                    }.onFailure { statusText = it.message ?: "登录失败" }
                                    busy = false
                                }
                            },
                            enabled = !busy && phone.isNotBlank() && smsCode.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentTextOn),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("登录", fontSize = 13.sp) }
                    }
                }
                else -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "将在内置浏览器中打开 ${currentPlatform?.displayName ?: ""} 登录页（已自动拦截外部唤端，避免白屏）。",
                            color = palette.textSecondary,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center
                        )
                        Text(statusText, color = palette.textMuted, fontSize = 12.sp)
                        Button(
                            onClick = {
                                val p = currentPlatform ?: return@Button
                                busy = true
                                statusText = "正在打开网页登录..."
                                scope.launch {
                                    runCatching {
                                        val res = p.webLogin()
                                        saveSession(p, res.credentials, res.nickname)
                                    }.onFailure { statusText = it.message ?: "网页登录未完成" }
                                    busy = false
                                }
                            },
                            enabled = !busy,
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentTextOn),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (busy) "登录中..." else "打开网页登录", fontSize = 13.sp) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val palette = LocalCodaPalette.current
    Box(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) palette.accentSoft else palette.surfaceElevated)
            .border(0.8.dp, if (selected) palette.accentBorder else palette.hairline, RoundedCornerShape(12.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (selected) palette.accent else palette.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}
