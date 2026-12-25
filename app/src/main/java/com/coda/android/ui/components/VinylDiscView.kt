package com.coda.android.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

@Composable
fun VinylDiscView(
    coverUrl: String?,
    isPlaying: Boolean,
    discSize: Dp,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "vinyl")
    val spinAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(22_000, easing = LinearEasing)),
        label = "vinylSpin"
    )
    val armAngle by animateFloatAsState(
        targetValue = if (isPlaying) 0f else -24f,
        animationSpec = tween(320),
        label = "toneArm"
    )

    Box(modifier = modifier.size(discSize + 18.dp), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(discSize)
                .shadow(28.dp, CircleShape, ambientColor = Color.Black, spotColor = Color.Black)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color(0xFF1F1F28), Color(0xFF0E0E14), Color(0xFF1A1A22), Color(0xFF09090D))
                    )
                )
                .border(2.dp, Color(0x28FFFFFF), CircleShape)
                .rotate(if (isPlaying) spinAngle else 0f),
            contentAlignment = Alignment.Center
        ) {
            if (!coverUrl.isNullOrBlank()) {
                AsyncImage(
                    model = coverUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(discSize * 0.62f)
                        .clip(CircleShape)
                        .border(3.dp, Color(0xFF181820), CircleShape)
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(discSize * 0.62f)
                        .clip(CircleShape)
                        .background(Color(0xFF222230)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.MusicNote, null, tint = accentColor, modifier = Modifier.size(discSize * 0.22f))
                }
            }
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF0B0B10))
                    .border(2.dp, Color(0x55FFFFFF), CircleShape)
            )
        }

        // 唱臂装饰
        Canvas(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(width = discSize * 0.36f, height = discSize * 0.56f)
                .graphicsLayer {
                    rotationZ = armAngle
                    transformOrigin = TransformOrigin(0.75f, 0.1f)
                }
        ) {
            val pivot = Offset(size.width * 0.75f, size.height * 0.1f)
            val tip = Offset(size.width * 0.36f, size.height * 0.84f)
            drawCircle(Color(0xFFDCDCE6), radius = 10f, center = pivot)
            drawCircle(Color(0xFF1E1E26), radius = 5f, center = pivot)
            drawLine(Color(0xFFCFCFD8), start = pivot, end = tip, strokeWidth = 5f)
            drawCircle(Color(0xFFFFFFFF), radius = 6f, center = tip)
        }
    }
}
