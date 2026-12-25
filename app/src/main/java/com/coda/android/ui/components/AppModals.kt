package com.coda.android.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.coda.android.core.model.DiagnosticLogEntry
import com.coda.android.core.model.DislikedSongEntry
import com.coda.android.core.model.LocalPlaylist
import com.coda.android.core.model.Song
import com.coda.android.ui.theme.LocalCodaPalette

@Composable
fun CenteredModalContainer(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val palette = LocalCodaPalette.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.modalScrim)
            .clickable { onDismiss() },
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = modifier
                .fillMaxWidth(0.90f)
                .widthIn(max = 540.dp)
                .heightIn(max = 620.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(palette.modalBg)
                .border(1.dp, palette.hairlineStrong, RoundedCornerShape(22.dp))
                .then(noRippleConsumeModifier())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = palette.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                if (trailing != null) trailing()
                else Text(
                    "关闭",
                    color = palette.accent,
                    fontSize = 13.sp,
                    modifier = Modifier.clickable { onDismiss() }.padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
            content()
        }
    }
}

@Composable
fun BioDetailDialog(title: String, bio: String, onDismiss: () -> Unit) {
    val palette = LocalCodaPalette.current
    CenteredModalContainer(title = "$title · 简介", onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 380.dp)
                .verticalScroll(rememberScrollState())
        ) {
            SelectionContainer {
                Text(bio, color = palette.textPrimary, fontSize = 13.sp, lineHeight = 22.sp)
            }
        }
    }
}

@Composable
fun PlaylistPickerModal(
    title: String = "添加到本地歌单",
    subtitle: String,
    playlists: List<LocalPlaylist>,
    onPick: (LocalPlaylist) -> Unit,
    onCreateQuick: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalCodaPalette.current
    CenteredModalContainer(title = title, onDismiss = onDismiss) {
        Text(
            subtitle,
            color = palette.textSecondary,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        LazyColumn(modifier = Modifier.heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(playlists, key = { idx, pl -> "${pl.id}:$idx" }) { _, pl ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.surfaceElevated)
                        .clickable { onPick(pl) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(pl.title, color = palette.textPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text("${pl.songs.size} 首", color = palette.textSecondary, fontSize = 12.sp)
                }
            }
        }
        Button(
            onClick = onCreateQuick,
            colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentTextOn),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("+ 新建本地歌单")
        }
    }
}

@Composable
fun QueueModal(
    queue: List<Song>,
    currentIndex: Int,
    onPlayAt: (Int) -> Unit,
    onRemoveAt: (Int) -> Unit,
    onMoveItem: (Int, Int) -> Unit = { _, _ -> },
    onClearQueue: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val palette = LocalCodaPalette.current
    val listState = rememberLazyListState()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val rowHeightPx = with(density) { 54.dp.toPx() }
    var draggingIndex by remember { mutableIntStateOf(-1) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        if (currentIndex in queue.indices) {
            listState.scrollToItem((currentIndex - 2).coerceAtLeast(0))
        }
    }

    CenteredModalContainer(
        title = "播放队列（${queue.size} 首）",
        onDismiss = onDismiss,
        trailing = {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (queue.isNotEmpty()) {
                    Text("清空", color = palette.danger, fontSize = 13.sp, modifier = Modifier.clickable { onClearQueue() })
                }
                Text("关闭", color = palette.accent, fontSize = 13.sp, modifier = Modifier.clickable { onDismiss() })
            }
        }
    ) {
        if (queue.isEmpty()) {
            Text("当前队列为空", color = palette.textSecondary, fontSize = 13.sp, modifier = Modifier.padding(20.dp))
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.heightIn(max = 390.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                itemsIndexed(queue, key = { idx, s -> "${s.stableKey}:$idx" }) { idx, s ->
                    val active = idx == currentIndex
                    val isDragging = draggingIndex == idx
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .zIndex(if (isDragging) 10f else 0f)
                            .graphicsLayer {
                                translationY = if (isDragging) dragOffsetY else 0f
                                scaleX = if (isDragging) 1.02f else 1f
                                scaleY = if (isDragging) 1.02f else 1f
                            }
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isDragging || active) palette.accentSoft else Color.Transparent)
                            .clickable { onPlayAt(idx) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                s.title,
                                color = if (active) palette.accent else palette.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${s.artistText} · ${platformDisplayLabel(s.provider)}",
                                color = palette.textSecondary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            "移除",
                            color = palette.textMuted,
                            fontSize = 11.sp,
                            modifier = Modifier.clickable { onRemoveAt(idx) }.padding(6.dp)
                        )
                        Icon(
                            imageVector = Icons.Rounded.DragHandle,
                            contentDescription = "拖动排序",
                            tint = if (isDragging) palette.accent else palette.textMuted,
                            modifier = Modifier
                                .size(28.dp)
                                .pointerInput(queue.size, idx) {
                                    detectVerticalDragGestures(
                                        onDragStart = {
                                            draggingIndex = idx
                                            dragOffsetY = 0f
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        },
                                        onDragEnd = {
                                            draggingIndex = -1
                                            dragOffsetY = 0f
                                        },
                                        onDragCancel = {
                                            draggingIndex = -1
                                            dragOffsetY = 0f
                                        },
                                        onVerticalDrag = { change, dragAmount ->
                                            change.consume()
                                            dragOffsetY += dragAmount
                                            val cur = draggingIndex
                                            if (cur < 0) return@detectVerticalDragGestures
                                            if (dragOffsetY > rowHeightPx * 0.72f && cur < queue.lastIndex) {
                                                onMoveItem(cur, cur + 1)
                                                draggingIndex = cur + 1
                                                dragOffsetY -= rowHeightPx
                                            } else if (dragOffsetY < -rowHeightPx * 0.72f && cur > 0) {
                                                onMoveItem(cur, cur - 1)
                                                draggingIndex = cur - 1
                                                dragOffsetY += rowHeightPx
                                            }
                                        }
                                    )
                                }
                                .padding(3.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DislikedSongsModal(
    entries: List<DislikedSongEntry>,
    onRemove: (String) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalCodaPalette.current
    CenteredModalContainer(
        title = "已屏蔽歌曲 (${entries.size})",
        onDismiss = onDismiss,
        trailing = {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (entries.isNotEmpty()) {
                    Text("清空", color = palette.danger, fontSize = 13.sp, modifier = Modifier.clickable { onClearAll() })
                }
                Text("关闭", color = palette.accent, fontSize = 13.sp, modifier = Modifier.clickable { onDismiss() })
            }
        }
    ) {
        if (entries.isEmpty()) {
            Text("暂无屏蔽记录", color = palette.textMuted, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
        } else {
            LazyColumn(modifier = Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(entries, key = { idx, e -> "${e.key}:$idx" }) { _, e ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.surfaceElevated)
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CodaAsyncCover(e.coverUrl, cornerRadius = 8.dp, modifier = Modifier.size(38.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(e.title.ifBlank { e.key }, color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${e.artists.joinToString(" / ").ifBlank { "未知歌手" }} · ${platformDisplayLabel(e.provider)}",
                                color = palette.textSecondary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text("移除", color = palette.accent, fontSize = 12.sp, modifier = Modifier.clickable { onRemove(e.key) }.padding(6.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun LogsModal(
    logs: List<DiagnosticLogEntry>,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalCodaPalette.current
    val context = LocalContext.current
    var levelFilter by remember { mutableStateOf("all") } // all | error | warn
    val filtered = remember(logs, levelFilter) {
        val rev = logs.reversed()
        when (levelFilter) {
            "error" -> rev.filter { it.level == "error" }
            "warn" -> rev.filter { it.level == "warn" || it.level == "error" }
            else -> rev
        }
    }

    CenteredModalContainer(
        title = "运行日志 (${filtered.size})",
        onDismiss = onDismiss,
        trailing = {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "复制",
                    color = palette.accent,
                    fontSize = 13.sp,
                    modifier = Modifier.clickable {
                        val txt = filtered.joinToString("\n") { "[${it.scope}:${it.level}] ${it.message}" }
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("Coda Logs", txt))
                    }
                )
                Text("清空", color = palette.danger, fontSize = 13.sp, modifier = Modifier.clickable { onClear() })
                Text("关闭", color = palette.textSecondary, fontSize = 13.sp, modifier = Modifier.clickable { onDismiss() })
            }
        }
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("all" to "全部", "warn" to "警告+", "error" to "仅错误").forEach { (lv, lbl) ->
                val active = levelFilter == lv
                Text(
                    lbl,
                    color = if (active) palette.accentTextOn else palette.textSecondary,
                    fontSize = 11.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) palette.accent else palette.surfaceElevated)
                        .clickable { levelFilter = lv }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
        if (filtered.isEmpty()) {
            Text("暂无匹配的插件或播放日志", color = palette.textSecondary, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
        } else {
            LazyColumn(modifier = Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(filtered, key = { idx, e -> "${e.timestamp}:$idx" }) { _, entry ->
                    val col = when (entry.level) {
                        "error" -> palette.danger
                        "warn" -> palette.warning
                        else -> palette.textSecondary
                    }
                    SelectionContainer {
                        Text("[${entry.scope}:${entry.level}] ${entry.message}", color = col, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}
