package com.coda.android.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlaylistPlay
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.coda.android.core.model.Song
import com.coda.android.ui.theme.LocalCodaPalette
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

@Composable
fun CodaAsyncCover(
    url: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 10.dp,
    isCircle: Boolean = false,
    placeholderIcon: ImageVector = Icons.Rounded.MusicNote,
    showBorder: Boolean = true
) {
    val palette = LocalCodaPalette.current
    val context = LocalContext.current
    val shape = if (isCircle) CircleShape else RoundedCornerShape(cornerRadius)
    val borderMod = if (showBorder) Modifier.border(0.5.dp, palette.hairline, shape) else Modifier

    Box(
        modifier = modifier
            .clip(shape)
            .background(palette.surfaceElevated)
            .then(borderMod),
        contentAlignment = Alignment.Center
    ) {
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(url)
                    .crossfade(240)
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize()
            )
        } else {
            Icon(
                imageVector = placeholderIcon,
                contentDescription = null,
                tint = palette.textMuted.copy(alpha = 0.7f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/**
 * 1:1 复刻鸿蒙播放页封面下方的居中对称珊瑚红跳动频谱条（高斯包络）。
 */
@Composable
fun AudioWaveformVisualizer(
    isPlaying: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier,
    barCount: Int = 24
) {
    var timeSec by remember { mutableFloatStateOf(0f) }
    val activity by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0.14f,
        animationSpec = tween(360),
        label = "waveActivity"
    )

    LaunchedEffect(isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            withFrameNanos { ns ->
                if (lastNs != 0L) {
                    val dt = ((ns - lastNs) / 1_000_000_000f).coerceAtMost(0.05f)
                    timeSec += dt
                }
                lastNs = ns
            }
        }
    }

    Canvas(modifier = modifier.height(22.dp)) {
        val count = barCount.coerceAtLeast(8)
        val slot = size.width / count
        val barWidth = (slot * 0.44f).coerceIn(2.dp.toPx(), 4.dp.toPx())
        val centerIdx = (count - 1) / 2f
        val maxH = size.height
        val minH = 3.dp.toPx()

        for (i in 0 until count) {
            val norm = (i - centerIdx) / (centerIdx.coerceAtLeast(1f))
            val envelope = exp(-(norm * norm) * 2.2f)
            val w1 = 0.5f + 0.5f * sin(timeSec * 5.6f + i * 0.65f)
            val w2 = 0.5f + 0.5f * sin(timeSec * 3.1f - i * 0.42f + 1.3f)
            val level = (w1 * 0.65f + w2 * 0.35f) * envelope * activity
            val h = (minH + (maxH - minH) * level).coerceIn(minH, maxH)
            val x = i * slot + (slot - barWidth) / 2f
            val y = (maxH - h) / 2f
            val alpha = (0.38f + 0.62f * envelope * activity.coerceAtLeast(0.45f)).coerceIn(0.32f, 1f)
            drawRoundRect(
                color = lerpColor(accentColor, Color.White, 0.25f * abs(norm)).copy(alpha = alpha),
                topLeft = Offset(x, y),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

private fun lerpColor(a: Color, b: Color, t: Float): Color {
    val f = t.coerceIn(0f, 1f)
    return Color(
        red = a.red + (b.red - a.red) * f,
        green = a.green + (b.green - a.green) * f,
        blue = a.blue + (b.blue - a.blue) * f,
        alpha = a.alpha + (b.alpha - a.alpha) * f
    )
}

/**
 * 无水波纹触摸拦截修饰符：挂在全屏播放页 / 详情页 / 二级子页 / 居中弹窗根容器上，
 * 彻底杜绝 Compose 纯背景 Box 的点击穿透（如点空白处误触底下的红心或歌曲行）。
 */
@Composable
fun noRippleConsumeModifier(): Modifier {
    val src = remember { MutableInteractionSource() }
    return Modifier.clickable(interactionSource = src, indication = null) {}
}

/**
 * 精致细轨道自绘滑块（播放进度条默认 3.5dp + 6dp 圆点；compact 模式 3dp + 4.5dp 圆点，用于音量与歌词缩放）。
 */
@Composable
fun CodaProgressSlider(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    accentColor: Color,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    trackColor: Color = Color(0x36FFFFFF)
) {
    var dragging by remember { mutableStateOf(false) }
    val thumbRadius by animateDpAsState(
        targetValue = if (compact) (if (dragging) 6.dp else 4.5.dp) else (if (dragging) 8.dp else 6.dp),
        animationSpec = tween(140),
        label = "thumbSize"
    )
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-4f)
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val boxH = if (compact) 24.dp else 28.dp
    val canvasH = if (compact) 16.dp else 20.dp
    val trackHDp = if (compact) 3.dp else 3.5.dp
    val padDp = if (compact) 5.5.dp else 7.dp

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(boxH)
            .pointerInput(valueRange) {
                detectTapGestures { offset ->
                    val ratio = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    onValueChange(valueRange.start + ratio * span)
                    onValueChangeFinished()
                }
            }
            .pointerInput(valueRange) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        val ratio = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        onValueChange(valueRange.start + ratio * span)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val ratio = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        onValueChange(valueRange.start + ratio * span)
                    },
                    onDragEnd = {
                        dragging = false
                        onValueChangeFinished()
                    },
                    onDragCancel = {
                        dragging = false
                        onValueChangeFinished()
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(canvasH)) {
            if (size.width < 1f || size.height < 1f) return@Canvas
            val cy = size.height / 2f
            val trackH = trackHDp.toPx()
            val pad = padDp.toPx()
            val usableW = (size.width - pad * 2).coerceAtLeast(1f)
            val activeX = pad + usableW * fraction

            drawRoundRect(
                color = trackColor,
                topLeft = Offset(pad, cy - trackH / 2f),
                size = Size(usableW, trackH),
                cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
            )
            if (fraction > 0f) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(accentColor.copy(alpha = 0.85f), accentColor),
                        startX = pad,
                        endX = activeX.coerceAtLeast(pad + 1f)
                    ),
                    topLeft = Offset(pad, cy - trackH / 2f),
                    size = Size((usableW * fraction).coerceAtLeast(trackH), trackH),
                    cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
                )
            }
            // 柔和圆点外晕与清晰描边（浅色主题下亦清晰可见）
            drawCircle(
                color = Color(0x38000000),
                radius = thumbRadius.toPx() + 1.8.dp.toPx(),
                center = Offset(activeX, cy)
            )
            drawCircle(
                color = Color.White,
                radius = thumbRadius.toPx(),
                center = Offset(activeX, cy)
            )
        }
    }
}

fun platformBrandColor(provider: String): Color = when (provider.lowercase()) {
    "netease", "wy" -> Color(0xFFFA2D48)
    "qq", "tx" -> Color(0xFF22C55E)
    "kugou", "kg" -> Color(0xFF38BDF8)
    "kuwo", "kw", "bodian" -> Color(0xFFFBBF24)
    "applemusic", "apple" -> Color(0xFFF472B6)
    "bilibili", "bili" -> Color(0xFFFB7299)
    "migu", "mg" -> Color(0xFFA855F7)
    else -> Color(0xFF9A9AA8)
}

fun platformDisplayLabel(provider: String): String = when (provider.lowercase()) {
    "netease", "wy" -> "网易云"
    "qq", "tx" -> "QQ音乐"
    "kugou", "kg" -> "酷狗"
    "kuwo", "kw" -> "酷我"
    "bodian" -> "波点"
    "applemusic", "apple" -> "Apple Music"
    "bilibili", "bili" -> "B站"
    "migu", "mg" -> "咪咕"
    "local" -> "本地"
    else -> provider
}

@Composable
fun PlatformTag(provider: String, modifier: Modifier = Modifier) {
    val palette = LocalCodaPalette.current
    if (provider.isBlank()) return
    val dotColor = platformBrandColor(provider)
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(palette.surfaceElevated)
            .border(0.5.dp, palette.hairline, RoundedCornerShape(6.dp))
            .padding(horizontal = 5.dp, vertical = 1.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Box(modifier = Modifier.size(5.dp).clip(CircleShape).background(dotColor))
        Text(
            text = platformDisplayLabel(provider),
            color = palette.textSecondary,
            fontSize = 9.sp,
            maxLines = 1
        )
    }
}

/**
 * 全站统一高质感歌曲行：支持序号、当前播放高亮、推荐理由、平台徽章与快捷操作。
 */
@Composable
fun CodaSongRow(
    song: Song,
    liked: Boolean,
    onClick: () -> Unit,
    onToggleLike: () -> Unit,
    onAddToPlaylist: () -> Unit,
    modifier: Modifier = Modifier,
    indexNumber: Int? = null,
    isCurrentPlaying: Boolean = false,
    reasonTag: String? = null,
    onPlayNext: (() -> Unit)? = null,
    trailingExtra: @Composable (() -> Unit)? = null
) {
    val palette = LocalCodaPalette.current
    val shape = RoundedCornerShape(14.dp)
    val bg = if (isCurrentPlaying) palette.accentSoft else palette.surfaceBg
    val borderColor = if (isCurrentPlaying) palette.accentBorder else palette.hairline

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .clip(shape)
            .background(bg)
            .border(if (isCurrentPlaying) 0.8.dp else 0.5.dp, borderColor, shape)
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (indexNumber != null) {
            Box(modifier = Modifier.width(26.dp), contentAlignment = Alignment.Center) {
                if (isCurrentPlaying) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(16.dp)
                    )
                } else {
                    Text(
                        text = "$indexNumber",
                        color = if (indexNumber <= 3) palette.accent else palette.textMuted,
                        fontSize = 12.sp,
                        fontWeight = if (indexNumber <= 3) FontWeight.Bold else FontWeight.Normal,
                        textAlign = TextAlign.Center
                    )
                }
            }
            Spacer(Modifier.width(4.dp))
        }
        CodaAsyncCover(
            url = song.coverUrl,
            cornerRadius = 9.dp,
            modifier = Modifier.size(46.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = song.title,
                color = if (isCurrentPlaying) palette.accent else palette.textPrimary,
                fontSize = 14.sp,
                fontWeight = if (isCurrentPlaying) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (song.provider.isNotBlank()) {
                    PlatformTag(song.provider)
                }
                Text(
                    text = song.artistText.ifBlank { "未知歌手" },
                    color = palette.textSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!reasonTag.isNullOrBlank()) {
                Text(
                    text = reasonTag,
                    color = palette.accent.copy(alpha = 0.9f),
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailingExtra != null) trailingExtra()
        if (onPlayNext != null) {
            Icon(
                imageVector = Icons.Rounded.PlaylistPlay,
                contentDescription = "下一首播放",
                tint = palette.textSecondary,
                modifier = Modifier.size(32.dp).clip(CircleShape).clickable { onPlayNext() }.padding(6.dp)
            )
        }
        Icon(
            imageVector = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            contentDescription = "喜欢",
            tint = if (liked) palette.accent else palette.textMuted,
            modifier = Modifier.size(32.dp).clip(CircleShape).clickable { onToggleLike() }.padding(6.dp)
        )
        Icon(
            imageVector = Icons.Rounded.Add,
            contentDescription = "加入歌单",
            tint = palette.textSecondary,
            modifier = Modifier.size(32.dp).clip(CircleShape).clickable { onAddToPlaylist() }.padding(6.dp)
        )
    }
}

/**
 * 与 CodaSearchBar 一致的圆角表单输入盒，替代生硬的原生 OutlinedTextField。
 */
@Composable
fun CodaInputBox(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else 8
) {
    val palette = LocalCodaPalette.current
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.surfaceElevated)
            .border(0.6.dp, palette.hairlineStrong, shape)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart
    ) {
        if (value.isEmpty()) {
            Text(
                text = placeholder,
                color = palette.textMuted,
                fontSize = 13.sp,
                lineHeight = 18.sp
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            minLines = minLines,
            maxLines = maxLines,
            textStyle = TextStyle(color = palette.textPrimary, fontSize = 13.sp, lineHeight = 19.sp),
            cursorBrush = SolidColor(palette.accent),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/**
 * 通用可拖拽排序列表（手势严格限定在右侧 ≡ 拖拽手柄上，绝不与外层 LazyColumn 滚动冲突）。
 * 同时支持轻触 ↑ / ↓ 兜底微调，带震动反馈与浮起高亮。
 */
@Composable
fun <T> DraggableOrderColumn(
    items: List<T>,
    keyOf: (T) -> String,
    labelOf: (T) -> String,
    onMove: (fromIndex: Int, toIndex: Int) -> Unit,
    modifier: Modifier = Modifier,
    badgeOf: ((Int, T) -> String?)? = null
) {
    val palette = LocalCodaPalette.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val rowHeightPx = with(density) { 50.dp.toPx() }
    var draggingIndex by remember { mutableIntStateOf(-1) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEachIndexed { idx, item ->
            val isDragging = draggingIndex == idx
            val itemKey = keyOf(item)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .zIndex(if (isDragging) 10f else 0f)
                    .graphicsLayer {
                        translationY = if (isDragging) dragOffsetY else 0f
                        scaleX = if (isDragging) 1.02f else 1f
                        scaleY = if (isDragging) 1.02f else 1f
                    }
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isDragging) palette.accentSoft else palette.surfaceElevated)
                    .border(
                        if (isDragging) 1.dp else 0.5.dp,
                        if (isDragging) palette.accent else palette.hairline,
                        RoundedCornerShape(12.dp)
                    )
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${idx + 1}",
                    color = if (idx == 0) palette.accent else palette.textMuted,
                    fontSize = 12.sp,
                    fontWeight = if (idx == 0) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.width(22.dp)
                )
                Text(
                    labelOf(item),
                    color = palette.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = if (isDragging) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                val badge = badgeOf?.invoke(idx, item)
                if (!badge.isNullOrBlank()) {
                    Text(
                        badge,
                        color = palette.accent,
                        fontSize = 10.sp,
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.accentSoft)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Text(
                    "↑",
                    color = if (idx > 0) palette.textSecondary else palette.textMuted.copy(alpha = 0.35f),
                    fontSize = 13.sp,
                    modifier = Modifier.clickable(enabled = idx > 0) { onMove(idx, idx - 1) }.padding(horizontal = 5.dp, vertical = 4.dp)
                )
                Text(
                    "↓",
                    color = if (idx < items.lastIndex) palette.textSecondary else palette.textMuted.copy(alpha = 0.35f),
                    fontSize = 13.sp,
                    modifier = Modifier.clickable(enabled = idx < items.lastIndex) { onMove(idx, idx + 1) }.padding(horizontal = 5.dp, vertical = 4.dp)
                )
                Icon(
                    imageVector = Icons.Rounded.DragHandle,
                    contentDescription = "拖动排序 ($itemKey)",
                    tint = if (isDragging) palette.accent else palette.textMuted,
                    modifier = Modifier
                        .size(30.dp)
                        .pointerInput(items.size, idx) {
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
                                    if (dragOffsetY > rowHeightPx * 0.72f && cur < items.lastIndex) {
                                        onMove(cur, cur + 1)
                                        draggingIndex = cur + 1
                                        dragOffsetY -= rowHeightPx
                                    } else if (dragOffsetY < -rowHeightPx * 0.72f && cur > 0) {
                                        onMove(cur, cur - 1)
                                        draggingIndex = cur - 1
                                        dragOffsetY += rowHeightPx
                                    }
                                }
                            )
                        }
                        .padding(4.dp)
                )
            }
        }
    }
}
