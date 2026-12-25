package com.coda.android.ui.components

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coda.android.core.model.DiagnosticLogEntry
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
                .fillMaxWidth(0.88f)
                .widthIn(max = 520.dp)
                .heightIn(max = 600.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(palette.modalBg)
                .border(1.dp, palette.hairlineStrong, RoundedCornerShape(22.dp))
                .clickable(enabled = false) {}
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
    song: Song,
    playlists: List<LocalPlaylist>,
    onPick: (LocalPlaylist) -> Unit,
    onCreateQuick: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalCodaPalette.current
    CenteredModalContainer(title = "添加到本地歌单", onDismiss = onDismiss) {
        Text(
            "${song.title} · ${song.artistText}",
            color = palette.textSecondary,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        LazyColumn(modifier = Modifier.heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(playlists, key = { it.id }) { pl ->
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
            colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color.White),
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
    onDismiss: () -> Unit
) {
    val palette = LocalCodaPalette.current
    CenteredModalContainer(title = "播放队列（${queue.size} 首）", onDismiss = onDismiss) {
        if (queue.isEmpty()) {
            Text("当前队列为空", color = palette.textSecondary, fontSize = 13.sp, modifier = Modifier.padding(20.dp))
        } else {
            LazyColumn(modifier = Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(queue) { idx, s ->
                    val active = idx == currentIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) palette.accentSoft else Color.Transparent)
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
                                "${s.artistText} · ${s.provider}",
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
    CenteredModalContainer(
        title = "运行日志（${logs.size}）",
        onDismiss = onDismiss,
        trailing = {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("清空", color = palette.danger, fontSize = 13.sp, modifier = Modifier.clickable { onClear() })
                Text("关闭", color = palette.accent, fontSize = 13.sp, modifier = Modifier.clickable { onDismiss() })
            }
        }
    ) {
        if (logs.isEmpty()) {
            Text("暂无插件或播放日志", color = palette.textSecondary, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
        } else {
            LazyColumn(modifier = Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(logs.reversed()) { entry ->
                    val col = when (entry.level) {
                        "error" -> palette.danger
                        "warn" -> Color(0xFFFF9F0A)
                        else -> Color(0xFFD1D1DC)
                    }
                    SelectionContainer {
                        Text("[${entry.scope}:${entry.level}] ${entry.message}", color = col, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}
