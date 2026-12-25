package com.coda.android.ui.components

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coda.android.AppRuntime
import com.coda.android.core.model.AudioQuality
import com.coda.android.core.model.Song
import com.coda.android.core.player.SwitchCandidate
import com.coda.android.core.player.SwitchCandidateKind
import com.coda.android.core.player.buildSmartRecommendations
import com.coda.android.core.player.computeCandidateReadinessTier
import com.coda.android.core.player.scoreCandidateMatch
import com.coda.android.core.player.shortQualityTag
import com.coda.android.ui.theme.LocalCodaPalette
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

private const val TAB_SMART = "__smart__"
private const val TAB_LX = "__lx__"

private data class SwitchTab(val id: String, val label: String)

/**
 * 1:1 复刻鸿蒙 `SourceSwitcherSheet.ets`：
 * - 打开弹窗立即自动并发（并发度 3）跨平台检索并增量回填「智能推荐」
 * - 顶部标签栏 `[智能推荐 | 各可用平台(加载/数/!) | 自定义音源(就绪/总)]`
 * - 就绪度层级 + 歌名/歌手/专辑/时长评分排序
 * - 原子切源：失败原歌不断音并就地标红展示失败原因
 */
@Composable
fun SourceSwitcherModal(
    runtime: AppRuntime,
    currentSong: Song,
    activeSourceLabel: String,
    desiredQuality: AudioQuality,
    onDismiss: () -> Unit
) {
    val palette = LocalCodaPalette.current
    val scope = rememberCoroutineScope()
    val accounts by runtime.accounts.collectAsState()

    val platforms = remember(currentSong.stableKey) {
        runtime.pluginManager.getEnabledPlatforms().filter { it.hasMember("playback.audio@1", "getAudioSource") || it.hasMember("playback.audio@1", "getAudioUrl") }
    }
    val lxRuntimes = remember(currentSong.stableKey) { runtime.pluginManager.getLxRuntimes() }
    val platformOrder = remember(platforms) { platforms.map { it.sourceId } }

    val tabs = remember(platforms, lxRuntimes) {
        buildList {
            add(SwitchTab(TAB_SMART, "智能推荐"))
            platforms.forEach { add(SwitchTab(it.sourceId, it.displayName.ifBlank { platformDisplayLabel(it.sourceId) })) }
            if (lxRuntimes.isNotEmpty()) add(SwitchTab(TAB_LX, "自定义音源"))
        }
    }

    var selectedTab by remember { mutableStateOf(TAB_SMART) }
    val byPlatform = remember { mutableStateMapOf<String, List<SwitchCandidate>>() }
    val fetchState = remember { mutableStateMapOf<String, String>() } // loading | done | error
    val failedReasons = remember { mutableStateMapOf<String, String>() }
    var switchingKey by remember { mutableStateOf("") }
    var statusVersion by remember { mutableIntStateOf(0) }

    val lxCandidates = remember(lxRuntimes, currentSong, desiredQuality, activeSourceLabel) {
        lxRuntimes.map { rt ->
            val key = "lx:${rt.id}"
            val labelName = rt.metadata.name.ifBlank { rt.id }
            SwitchCandidate(
                key = key,
                kind = SwitchCandidateKind.LX_SOURCE,
                sourceId = rt.id,
                sourceName = labelName,
                song = currentSong,
                badgeText = "LX 音源",
                qualityHint = shortQualityTag(desiredQuality),
                durationMs = currentSong.durationMs,
                score = 135,
                isCurrentPlaying = activeSourceLabel.contains(labelName)
            )
        }
    }

    fun readinessTier(c: SwitchCandidate): Int {
        val isFailed = c.key in failedReasons
        if (c.kind == SwitchCandidateKind.LX_SOURCE) {
            val ready = lxRuntimes.firstOrNull { it.id == c.sourceId }?.isReady == true
            return computeCandidateReadinessTier(c.kind, c.isCurrentPlaying, isFailed, ready, false, false)
        }
        val plat = platforms.firstOrNull { it.sourceId == c.sourceId }
        val hasAuth = plat?.canLogin() == true
        val loggedIn = accounts.any { it.provider == c.sourceId }
        return computeCandidateReadinessTier(c.kind, c.isCurrentPlaying, isFailed, plat != null, hasAuth, loggedIn)
    }

    // 打开弹窗立即自动并发检索（Semaphore 并发度 3），无需手动点击！
    LaunchedEffect(currentSong.stableKey, desiredQuality) {
        byPlatform.clear()
        fetchState.clear()
        failedReasons.clear()
        val query = "${currentSong.title} ${currentSong.artistText.substringBefore(" /")}".trim()
        val qTag = shortQualityTag(desiredQuality)
        val sem = Semaphore(3)

        platforms.map { p ->
            async {
                fetchState[p.sourceId] = "loading"
                sem.withPermit {
                    runCatching {
                        val hits = if (p.canSearch() && query.isNotEmpty()) p.searchSongs(query, 8) else emptyList()
                        val list = mutableListOf<SwitchCandidate>()
                        var hasSelf = false
                        for (s in hits) {
                            if (p.sourceId == currentSong.provider && s.id == currentSong.id) hasSelf = true
                            val active = activeSourceLabel.contains(p.displayName) && s.id == currentSong.id
                            list.add(
                                SwitchCandidate(
                                    key = "ps:${p.sourceId}:${s.id}",
                                    kind = SwitchCandidateKind.PLATFORM_SONG,
                                    sourceId = p.sourceId,
                                    sourceName = p.displayName,
                                    song = s,
                                    badgeText = p.displayName,
                                    qualityHint = qTag,
                                    durationMs = s.durationMs,
                                    score = scoreCandidateMatch(currentSong, s),
                                    isCurrentPlaying = active
                                )
                            )
                        }
                        if (p.sourceId == currentSong.provider && !hasSelf) {
                            list.add(
                                SwitchCandidate(
                                    key = "ps:${p.sourceId}:${currentSong.id}",
                                    kind = SwitchCandidateKind.PLATFORM_SONG,
                                    sourceId = p.sourceId,
                                    sourceName = p.displayName,
                                    song = currentSong,
                                    badgeText = p.displayName,
                                    qualityHint = qTag,
                                    durationMs = currentSong.durationMs,
                                    score = scoreCandidateMatch(currentSong, currentSong),
                                    isCurrentPlaying = activeSourceLabel.contains(p.displayName)
                                )
                            )
                        }
                        list.sortWith { a, b ->
                            if (a.isCurrentPlaying != b.isCurrentPlaying) if (a.isCurrentPlaying) -1 else 1
                            else b.score - a.score
                        }
                        list
                    }.onSuccess { list ->
                        byPlatform[p.sourceId] = list
                        fetchState[p.sourceId] = "done"
                        statusVersion++
                    }.onFailure {
                        fetchState[p.sourceId] = "error"
                        statusVersion++
                    }
                }
            }
        }.awaitAll()
    }

    val visibleItems = remember(selectedTab, statusVersion, failedReasons.size) {
        when (selectedTab) {
            TAB_SMART -> buildSmartRecommendations(
                byPlatform = byPlatform,
                directCandidates = lxCandidates,
                platformOrder = platformOrder,
                maxPerPlatform = 4,
                tierResolver = ::readinessTier
            )
            TAB_LX -> lxCandidates
            else -> byPlatform[selectedTab].orEmpty()
        }
    }

    val anyLoading = fetchState.values.any { it == "loading" }

    CenteredModalContainer(
        title = "切换歌曲平台",
        onDismiss = onDismiss
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "当前：${currentSong.title} · ${activeSourceLabel.ifBlank { platformDisplayLabel(currentSong.provider) }}",
                color = palette.textSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            // 横向标签栏
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                tabs.forEach { tab ->
                    val label = when (tab.id) {
                        TAB_SMART -> if (anyLoading) "智能推荐…" else "智能推荐 (${visibleItems.size})"
                        TAB_LX -> {
                            val ready = lxRuntimes.count { it.isReady }
                            "自定义音源 ($ready/${lxRuntimes.size})"
                        }
                        else -> when (fetchState[tab.id]) {
                            "loading" -> "${tab.label}…"
                            "error" -> "${tab.label} (!)"
                            "done" -> "${tab.label} (${byPlatform[tab.id]?.size ?: 0})"
                            else -> tab.label
                        }
                    }
                    val active = selectedTab == tab.id
                    val isErr = fetchState[tab.id] == "error"
                    Text(
                        label,
                        color = when {
                            isErr -> palette.danger
                            active -> palette.accentTextOn
                            else -> palette.textSecondary
                        },
                        fontSize = 11.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (active) palette.accent else palette.surfaceElevated)
                            .border(0.6.dp, if (isErr) palette.danger else if (active) Color.Transparent else palette.hairline, RoundedCornerShape(12.dp))
                            .clickable { selectedTab = tab.id }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            if (visibleItems.isEmpty() && anyLoading) {
                Box(modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(color = palette.accent, modifier = Modifier.size(28.dp))
                        Text("正在并发检索各平台同曲...", color = palette.textSecondary, fontSize = 12.sp)
                    }
                }
            } else if (visibleItems.isEmpty()) {
                Text("当前标签暂无可用候选音源", color = palette.textMuted, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    itemsIndexed(visibleItems, key = { idx, item -> "${item.key}:$idx" }) { _, item ->
                        val failedReason = failedReasons[item.key]
                        val isSwitching = switchingKey == item.key
                        val hasAuth = platforms.firstOrNull { it.sourceId == item.sourceId }?.canLogin() == true
                        val loggedIn = accounts.any { it.provider == item.sourceId }
                        val lxReady = lxRuntimes.firstOrNull { it.id == item.sourceId }?.isReady == true

                        val statusText = when {
                            failedReason != null -> "不可用 · ${failedReason.take(18)}"
                            item.isCurrentPlaying -> "当前播放"
                            item.kind == SwitchCandidateKind.LX_SOURCE -> if (lxReady) "LX · 就绪" else "LX · 异常"
                            hasAuth -> if (loggedIn) "已登录" else "未登录"
                            else -> "就绪"
                        }
                        val statusColor = when {
                            failedReason != null -> palette.danger
                            item.isCurrentPlaying -> palette.accent
                            item.kind == SwitchCandidateKind.LX_SOURCE -> if (lxReady) palette.success else palette.warning
                            hasAuth -> if (loggedIn) palette.success else palette.textMuted
                            else -> Color(0xFF64C7FF)
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (item.isCurrentPlaying) palette.accentSoft else palette.surfaceElevated)
                                .border(0.6.dp, if (failedReason != null) palette.danger.copy(alpha = 0.6f) else if (item.isCurrentPlaying) palette.accentBorder else palette.hairline, RoundedCornerShape(12.dp))
                                .clickable(enabled = switchingKey.isEmpty()) {
                                    switchingKey = item.key
                                    scope.launch {
                                        val srcId = if (item.kind == SwitchCandidateKind.LX_SOURCE) "lx:${item.sourceId}" else item.sourceId
                                        val cand = if (item.kind == SwitchCandidateKind.LX_SOURCE) null else item.song
                                        val res = runtime.player.trySwitchCandidate(srcId, cand)
                                        switchingKey = ""
                                        if (res.isSuccess) {
                                            runtime.showToast("已切换至 ${item.sourceName}")
                                            onDismiss()
                                        } else {
                                            failedReasons[item.key] = res.exceptionOrNull()?.message ?: "解析失败"
                                            statusVersion++
                                        }
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        if (item.kind == SwitchCandidateKind.LX_SOURCE) item.sourceName else item.song.title,
                                        color = palette.textPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Text(item.badgeText, color = palette.textSecondary, fontSize = 10.sp)
                                    Text(item.qualityHint, color = palette.accent, fontSize = 10.sp)
                                }
                                Text(
                                    if (item.kind == SwitchCandidateKind.LX_SOURCE) "洛雪自定义音源脚本"
                                    else "${item.song.artistText}${item.song.album?.name?.takeIf(String::isNotBlank)?.let { " · $it" } ?: ""}${if (item.durationMs > 0) " · ${formatShortMs(item.durationMs)}" else ""}",
                                    color = palette.textSecondary,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            if (isSwitching) {
                                CircularProgressIndicator(color = palette.accent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            } else {
                                Text(statusText, color = statusColor, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatShortMs(ms: Long): String {
    val s = (ms / 1000L).coerceAtLeast(0L)
    return String.format("%d:%02d", s / 60L, s % 60L)
}
