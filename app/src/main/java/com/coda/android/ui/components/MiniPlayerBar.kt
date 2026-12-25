package com.coda.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coda.android.core.model.PlaybackStatus
import com.coda.android.core.player.PlayerProgressState
import com.coda.android.core.player.PlayerUiState
import com.coda.android.ui.theme.LocalCodaPalette
import kotlinx.coroutines.flow.StateFlow

/**
 * 独立底部迷你播放条（1:1 对齐鸿蒙 v0.8.4 + 深浅主题适配）：
 * 单独订阅高频 `progressState`，绝不触发主壳全屏重组。
 * 底部 2dp 进度条水平内缩 26dp 对齐 30dp 圆角胶囊底边，严禁溢出圆角。
 */
@Composable
fun MiniPlayerBar(
    uiState: PlayerUiState,
    progressFlow: StateFlow<PlayerProgressState>,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalCodaPalette.current
    val progress by progressFlow.collectAsState()
    val song = uiState.currentSong
    val ratio = if (progress.durationMs > 0L) {
        (progress.positionMs.toFloat() / progress.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val shape = RoundedCornerShape(30.dp)
    val ctrlBg = if (palette.isLight) Color(0x12000000) else Color(0x20FFFFFF)
    val trackBg = if (palette.isLight) Color(0x18000000) else Color(0x22FFFFFF)

    Box(
        modifier = modifier
            .height(60.dp)
            .shadow(
                elevation = if (palette.isLight) 12.dp else 18.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = if (palette.isLight) 0.14f else 0.7f),
                spotColor = Color.Black.copy(alpha = if (palette.isLight) 0.16f else 0.8f)
            )
            .clip(shape)
            .background(palette.glassBg)
            .border(0.7.dp, palette.hairlineStrong, shape)
            .clickable { onExpand() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .padding(start = 10.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CodaAsyncCover(
                url = song?.coverUrl,
                cornerRadius = 11.dp,
                modifier = Modifier.size(42.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = song?.title ?: "未在播放",
                    color = palette.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = song?.artistText?.ifBlank { platformDisplayLabel(song.provider) } ?: "Coda · 点击展开播放页",
                    color = palette.textSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(ctrlBg)
                    .clickable { onTogglePlay() },
                contentAlignment = Alignment.Center
            ) {
                if (uiState.status == PlaybackStatus.LOADING) {
                    CircularProgressIndicator(color = palette.textPrimary, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                } else {
                    Icon(
                        imageVector = if (uiState.status == PlaybackStatus.PLAYING) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = palette.textPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable { onNext() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.SkipNext, null, tint = palette.textPrimary.copy(alpha = 0.88f), modifier = Modifier.size(21.dp))
            }
        }

        if (progress.durationMs > 0L) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 26.dp, vertical = 1.dp)
                    .height(2.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(trackBg)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(ratio)
                        .height(2.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(palette.accent)
                )
            }
        }
    }
}
