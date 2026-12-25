package com.coda.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.coda.android.core.app.TASTE_MODE_HYBRID
import com.coda.android.core.app.TASTE_MODE_LOCAL
import com.coda.android.core.app.TASTE_MODE_PLATFORM
import com.coda.android.core.app.createTastePreferenceFromMode
import com.coda.android.core.app.formatTasteModeLabel
import com.coda.android.core.app.formatTasteSummary
import com.coda.android.core.app.inferTastePresetMode
import com.coda.android.core.app.isItemSelected
import com.coda.android.core.app.toggleItemSelection
import com.coda.android.ui.theme.LocalCodaPalette
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

private data class PlatformPlRow(val key: String, val provider: String, val title: String, val trackCount: Int)

/**
 * 1:1 复刻鸿蒙 `TasteSettingsSheet.ets`：
 * 3 分段 Tab（基础与平台 / 本地歌单 / 平台歌单按平台折叠分组）+ 快捷预设 + 召回平台多选 + 逐歌单「参考 / 去重」。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TasteSettingsModal(
    runtime: AppRuntime,
    onOpenDisliked: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalCodaPalette.current
    val initialCfg by runtime.tastePreference.collectAsState()
    val localPlaylists by runtime.localPlaylists.collectAsState()
    val likedSongs by runtime.likedSongs.collectAsState()
    val dislikedEntries by runtime.dislikedEntries.collectAsState()

    var activeTab by remember { mutableIntStateOf(0) }
    var draft by remember { mutableStateOf(initialCfg) }
    var platformRows by remember { mutableStateOf<List<PlatformPlRow>>(emptyList()) }
    var loadingPlatform by remember { mutableStateOf(false) }
    var platformTip by remember { mutableStateOf("") }
    val expandedProviders = remember { mutableStateListOf<String>() }

    val recallPlatforms = remember {
        runtime.pluginManager.getEnabledPlatforms().filter { it.canSearch() || it.hasMember("catalog@1", "getSimilarSongs") }
    }
    val allLocalIds = remember(localPlaylists) { localPlaylists.map { it.id } }
    val allPlatformKeys = remember(platformRows) { platformRows.map { it.key } }
    val allRecallIds = remember(recallPlatforms) { recallPlatforms.map { it.sourceId } }

    LaunchedEffect(Unit) {
        val loggedInIds = runtime.accounts.value.map { it.provider }.toSet()
        val eligible = runtime.pluginManager.getEnabledPlatforms()
            .filter { it.sourceId in loggedInIds && it.hasMember("library@1", "getUserPlaylists") }
        if (eligible.isEmpty()) {
            platformTip = "未读取到已登录平台歌单（可先在「平台账号管理」登录）"
            return@LaunchedEffect
        }
        loadingPlatform = true
        val out = coroutineScope {
            eligible.map { p ->
                async {
                    val list = withTimeoutOrNull(4_500L) {
                        runCatching { p.getUserPlaylists() }.getOrNull().orEmpty()
                    }.orEmpty()
                    list.map { pl ->
                        val prov = pl.provider.ifBlank { p.sourceId }
                        PlatformPlRow("$prov:${pl.id}", prov, pl.title, pl.trackCount ?: 0)
                    }
                }
            }.awaitAll().flatten()
        }
        platformRows = out
        if (out.isEmpty()) platformTip = "未读取到已登录平台歌单（可先在「平台账号管理」登录）"
        else if (expandedProviders.isEmpty()) expandedProviders.add(out.first().provider)
        loadingPlatform = false
    }

    val summary = formatTasteSummary(draft, allLocalIds, allPlatformKeys, allRecallIds)

    CenteredModalContainer(title = "推荐设置与歌单筛选", onDismiss = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(summary, color = palette.textSecondary, fontSize = 11.sp, maxLines = 2)

            // 3 分段 Tab
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                listOf("基础与平台", "本地歌单 (${localPlaylists.size})", "平台歌单 (${platformRows.size})").forEachIndexed { idx, lbl ->
                    val active = activeTab == idx
                    Box(
                        modifier = Modifier
                            .weight(1f).height(34.dp).clip(RoundedCornerShape(12.dp))
                            .background(if (active) palette.accentSoft else palette.surfaceElevated)
                            .border(0.7.dp, if (active) palette.accentBorder else palette.hairline, RoundedCornerShape(12.dp))
                            .clickable { activeTab = idx },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(lbl, color = if (active) palette.accent else palette.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 330.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (activeTab) {
                    0 -> {
                        item {
                            Text("快捷预设", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(6.dp))
                            val curPreset = inferTastePresetMode(draft)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                listOf(TASTE_MODE_LOCAL, TASTE_MODE_HYBRID, TASTE_MODE_PLATFORM).forEach { m ->
                                    val active = curPreset == m
                                    Box(
                                        modifier = Modifier
                                            .weight(1f).height(32.dp).clip(RoundedCornerShape(12.dp))
                                            .background(if (active) palette.accent else palette.surfaceElevated)
                                            .clickable {
                                                val base = createTastePreferenceFromMode(m)
                                                draft = base.copy(
                                                    useListeningStats = draft.useListeningStats,
                                                    recallPlatformMode = draft.recallPlatformMode,
                                                    selectedRecallPlatformIds = draft.selectedRecallPlatformIds
                                                )
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(formatTasteModeLabel(m), color = if (active) palette.accentTextOn else palette.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                    }
                                }
                            }
                        }
                        item {
                            DualToggleRow("本地「我喜欢的音乐」(${likedSongs.size})", draft.includeLocalLiked, draft.dedupLocalLiked,
                                onSeed = { draft = draft.copy(includeLocalLiked = it) },
                                onDedup = { draft = draft.copy(dedupLocalLiked = it) })
                        }
                        item {
                            DualToggleRow("平台「我喜欢的音乐」", draft.includePlatformLiked, draft.dedupPlatformLiked,
                                onSeed = { draft = draft.copy(includePlatformLiked = it) },
                                onDedup = { draft = draft.copy(dedupPlatformLiked = it) })
                        }
                        item {
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("融合本地听歌统计偏好", color = palette.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                Switch(
                                    checked = draft.useListeningStats,
                                    onCheckedChange = { draft = draft.copy(useListeningStats = it) },
                                    colors = SwitchDefaults.colors(checkedTrackColor = palette.accent, checkedThumbColor = Color.White)
                                )
                            }
                        }
                        item {
                            Text("参与召回的推荐平台（不勾选则不召回）", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(6.dp))
                            if (recallPlatforms.isEmpty()) Text("暂无可用搜索平台", color = palette.textMuted, fontSize = 12.sp)
                            else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                recallPlatforms.forEach { p ->
                                    val sel = isItemSelected(draft.recallPlatformMode, draft.selectedRecallPlatformIds, p.sourceId)
                                    Text(
                                        p.displayName.ifBlank { platformDisplayLabel(p.sourceId) },
                                        color = if (sel) palette.accentTextOn else palette.textSecondary,
                                        fontSize = 11.sp,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (sel) palette.accent else palette.surfaceElevated)
                                            .border(0.5.dp, if (sel) Color.Transparent else palette.hairline, RoundedCornerShape(12.dp))
                                            .clickable {
                                                val (m, ids) = toggleItemSelection(draft.recallPlatformMode, draft.selectedRecallPlatformIds, allRecallIds, p.sourceId)
                                                draft = draft.copy(recallPlatformMode = m, selectedRecallPlatformIds = ids)
                                            }
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                        item {
                            Text(
                                "管理不感兴趣 / 已屏蔽歌曲 (${dislikedEntries.size}) ›",
                                color = palette.accent,
                                fontSize = 12.sp,
                                modifier = Modifier.clickable {
                                    onDismiss()
                                    onOpenDisliked()
                                }.padding(vertical = 6.dp)
                            )
                        }
                    }

                    1 -> {
                        if (localPlaylists.isEmpty()) {
                            item { Text("暂无本地歌单", color = palette.textMuted, fontSize = 13.sp, modifier = Modifier.padding(12.dp)) }
                        } else {
                            itemsIndexed(localPlaylists, key = { idx, pl -> "${pl.id}:$idx" }) { _, pl ->
                                val seedOn = isItemSelected(draft.localPlaylistSeedMode, draft.selectedLocalSeedPlaylistIds, pl.id)
                                val dedupOn = isItemSelected(draft.localPlaylistDedupMode, draft.selectedLocalDedupPlaylistIds, pl.id)
                                DualToggleRow("${pl.title} (${pl.songs.size})", seedOn, dedupOn,
                                    onSeed = {
                                        val (m, ids) = toggleItemSelection(draft.localPlaylistSeedMode, draft.selectedLocalSeedPlaylistIds, allLocalIds, pl.id)
                                        draft = draft.copy(localPlaylistSeedMode = m, selectedLocalSeedPlaylistIds = ids)
                                    },
                                    onDedup = {
                                        val (m, ids) = toggleItemSelection(draft.localPlaylistDedupMode, draft.selectedLocalDedupPlaylistIds, allLocalIds, pl.id)
                                        draft = draft.copy(localPlaylistDedupMode = m, selectedLocalDedupPlaylistIds = ids)
                                    }
                                )
                            }
                        }
                    }

                    else -> {
                        if (loadingPlatform) {
                            item { Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = palette.accent) } }
                        } else if (platformRows.isEmpty()) {
                            item { Text(platformTip.ifBlank { "暂无平台歌单" }, color = palette.textMuted, fontSize = 12.sp, modifier = Modifier.padding(12.dp)) }
                        } else {
                            val grouped = platformRows.groupBy { it.provider }
                            grouped.forEach { (provider, rows) ->
                                val expanded = provider in expandedProviders
                                item(key = "grp:$provider") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(palette.surfaceElevated)
                                            .clickable { if (expanded) expandedProviders.remove(provider) else expandedProviders.add(provider) }
                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("${if (expanded) "▾" else "▸"} ${platformDisplayLabel(provider)} (${rows.size})", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                        Text("全参考", color = palette.accent, fontSize = 11.sp, modifier = Modifier.clickable {
                                            val keys = rows.map { it.key }.toSet()
                                            val cur = (if (draft.platformPlaylistSeedMode == "all") allPlatformKeys else draft.selectedPlatformSeedPlaylistKeys).toMutableSet()
                                            cur.addAll(keys)
                                            draft = draft.copy(
                                                platformPlaylistSeedMode = if (cur.size >= allPlatformKeys.size) "all" else "selected",
                                                selectedPlatformSeedPlaylistKeys = if (cur.size >= allPlatformKeys.size) emptyList() else cur.toList()
                                            )
                                        }.padding(horizontal = 6.dp))
                                        Text("全去重", color = palette.textSecondary, fontSize = 11.sp, modifier = Modifier.clickable {
                                            val keys = rows.map { it.key }.toSet()
                                            val cur = (if (draft.platformPlaylistDedupMode == "all") allPlatformKeys else draft.selectedPlatformDedupPlaylistKeys).toMutableSet()
                                            cur.addAll(keys)
                                            draft = draft.copy(
                                                platformPlaylistDedupMode = if (cur.size >= allPlatformKeys.size) "all" else "selected",
                                                selectedPlatformDedupPlaylistKeys = if (cur.size >= allPlatformKeys.size) emptyList() else cur.toList()
                                            )
                                        }.padding(horizontal = 6.dp))
                                    }
                                }
                                if (expanded) {
                                    itemsIndexed(rows, key = { idx, r -> "${r.key}:$idx" }) { _, row ->
                                        val seedOn = isItemSelected(draft.platformPlaylistSeedMode, draft.selectedPlatformSeedPlaylistKeys, row.key)
                                        val dedupOn = isItemSelected(draft.platformPlaylistDedupMode, draft.selectedPlatformDedupPlaylistKeys, row.key)
                                        DualToggleRow("${row.title} (${row.trackCount})", seedOn, dedupOn,
                                            onSeed = {
                                                val (m, ids) = toggleItemSelection(draft.platformPlaylistSeedMode, draft.selectedPlatformSeedPlaylistKeys, allPlatformKeys, row.key)
                                                draft = draft.copy(platformPlaylistSeedMode = m, selectedPlatformSeedPlaylistKeys = ids)
                                            },
                                            onDedup = {
                                                val (m, ids) = toggleItemSelection(draft.platformPlaylistDedupMode, draft.selectedPlatformDedupPlaylistKeys, allPlatformKeys, row.key)
                                                draft = draft.copy(platformPlaylistDedupMode = m, selectedPlatformDedupPlaylistKeys = ids)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated, contentColor = palette.textPrimary),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                ) { Text("取消", fontSize = 13.sp) }
                Button(
                    onClick = {
                        runtime.setTastePreference(draft)
                        runtime.showToast("推荐筛选已保存")
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentTextOn),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                ) { Text("保存并刷新", fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

@Composable
private fun DualToggleRow(
    title: String,
    seedChecked: Boolean,
    dedupChecked: Boolean,
    onSeed: (Boolean) -> Unit,
    onDedup: (Boolean) -> Unit
) {
    val palette = LocalCodaPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.surfaceElevated.copy(alpha = 0.65f))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, color = palette.textPrimary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(
            "参考",
            color = if (seedChecked) palette.accentTextOn else palette.textMuted,
            fontSize = 10.sp,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(if (seedChecked) palette.accent else palette.surfaceBg)
                .clickable { onSeed(!seedChecked) }
                .padding(horizontal = 8.dp, vertical = 4.dp)
        )
        Text(
            "去重",
            color = if (dedupChecked) palette.textPrimary else palette.textMuted,
            fontSize = 10.sp,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(if (dedupChecked) palette.accentSoft else palette.surfaceBg)
                .border(0.6.dp, if (dedupChecked) palette.accentBorder else palette.hairline, RoundedCornerShape(8.dp))
                .clickable { onDedup(!dedupChecked) }
                .padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}
