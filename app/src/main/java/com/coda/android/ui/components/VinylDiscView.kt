package com.coda.android.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 1:1 复刻鸿蒙 `VinylDiscView`：
 * - 135° 五段黑胶光泽渐变 + 三层同心微细音轨环
 * - 连续累加角度（暂停原地定格，恢复无缝续转）
 * - 金属轴孔圆点 + 右上角拟物唱针臂（播放落针 / 暂停抬起）
 */
@Composable
fun VinylDiscView(
    coverUrl: String?,
    isPlaying: Boolean,
    discSize: Dp,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    var discAngle by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            withFrameNanos { ns ->
                if (lastNs != 0L) {
                    val dt = ((ns - lastNs) / 1_000_000_000f).coerceAtMost(0.05f)
                    // 约 20 秒转完一圈（18 度/秒）
                    discAngle = (discAngle + 18f * dt) % 360f
                }
                lastNs = ns
            }
        }
    }

    val armAngle by animateFloatAsState(
        targetValue = if (isPlaying) 14f else -22f,
        animationSpec = tween(360, easing = FastOutSlowInEasing),
        label = "toneArm"
    )

    Box(modifier = modifier.size(discSize + 24.dp), contentAlignment = Alignment.Center) {
        // 1. 黑胶盘面旋转容器
        Box(
            modifier = Modifier
                .size(discSize)
                .shadow(32.dp, CircleShape, ambientColor = Color.Black, spotColor = Color.Black)
                .graphicsLayer { rotationZ = discAngle }
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        0.0f to Color(0xFF2B2B36),
                        0.34f to Color(0xFF0E0E14),
                        0.52f to Color(0xFF272732),
                        0.76f to Color(0xFF0B0B10),
                        1.0f to Color(0xFF23232D)
                    )
                )
                .border(1.5.dp, Color(0x2EFFFFFF), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            // 同心微细音轨环
            Canvas(modifier = Modifier.matchParentSize()) {
                val c = Offset(size.width / 2f, size.height / 2f)
                val r = size.minDimension / 2f
                listOf(0.92f, 0.85f, 0.78f, 0.71f).forEachIndexed { idx, frac ->
                    drawCircle(
                        color = Color.White.copy(alpha = if (idx % 2 == 0) 0.08f else 0.05f),
                        radius = r * frac,
                        center = c,
                        style = Stroke(width = 1.dp.toPx())
                    )
                }
            }

            // 中央圆形封面
            if (!coverUrl.isNullOrBlank()) {
                CodaAsyncCover(
                    url = coverUrl,
                    isCircle = true,
                    showBorder = false,
                    modifier = Modifier
                        .size(discSize * 0.60f)
                        .border(4.dp, Color(0xFF16161E), CircleShape)
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(discSize * 0.60f)
                        .clip(CircleShape)
                        .background(Color(0xFF1E1E28))
                        .border(4.dp, Color(0xFF16161E), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(discSize * 0.18f)
                    )
                }
            }

            // 中央金属轴孔圆点
            Box(
                modifier = Modifier
                    .size((discSize * 0.055f).coerceAtLeast(12.dp))
                    .clip(CircleShape)
                    .background(Color(0xFF2C2C38))
                    .border(2.dp, Color(0x66FFFFFF), CircleShape)
            )
        }

        // 2. 右上角精致唱针臂（播放时落针，暂停时抬起）
        Canvas(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(width = discSize * 0.34f, height = discSize * 0.62f)
                .graphicsLayer {
                    rotationZ = armAngle
                    transformOrigin = TransformOrigin(0.76f, 0.09f)
                }
        ) {
            val pivot = Offset(size.width * 0.76f, size.height * 0.09f)
            val armEnd = Offset(pivot.x, size.height * 0.72f)
            val armW = 4.5.dp.toPx()

            // 唱臂阴影与金属杆
            drawLine(
                color = Color(0x55000000),
                start = pivot + Offset(-2.dp.toPx(), 4.dp.toPx()),
                end = armEnd + Offset(-2.dp.toPx(), 4.dp.toPx()),
                strokeWidth = armW
            )
            drawLine(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color(0xFFDADAE6), Color(0xFF7D7D92)),
                    startX = pivot.x - armW,
                    endX = pivot.x + armW
                ),
                start = pivot,
                end = armEnd,
                strokeWidth = armW
            )
            // 倾角唱头
            rotate(degrees = 22f, pivot = armEnd) {
                drawRoundRect(
                    color = Color(0xFFE0E0EC),
                    topLeft = Offset(armEnd.x - 5.dp.toPx(), armEnd.y - 2.dp.toPx()),
                    size = Size(10.dp.toPx(), 20.dp.toPx()),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                )
            }
            // 枢轴圆盘
            drawCircle(Color(0xFF282834), radius = 12.dp.toPx(), center = pivot)
            drawCircle(Color(0x55FFFFFF), radius = 12.dp.toPx(), center = pivot, style = Stroke(width = 1.4.dp.toPx()))
            drawCircle(Color(0xFFB8B8C8), radius = 5.dp.toPx(), center = pivot)
        }
    }
}
