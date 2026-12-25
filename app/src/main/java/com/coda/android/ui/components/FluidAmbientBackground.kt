package com.coda.android.ui.components

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.sin

data class FluidColorSet(
    val primary: Color = Color(0xFF3A1D2C),
    val secondary: Color = Color(0xFF1C2338),
    val tertiary: Color = Color(0xFF2B2038),
    val base: Color = Color(0xFF0A0A10)
)

private fun darkenForBackdrop(raw: Int, factor: Float = 0.55f): Color {
    val c = Color(raw)
    return lerp(Color(0xFF09090E), c, factor.coerceIn(0.15f, 0.85f))
}

@Composable
private fun rememberCoverFluidColors(coverUrl: String?, fallbackAccent: Color): FluidColorSet {
    val context = LocalContext.current
    val fallback = remember(fallbackAccent) {
        FluidColorSet(
            primary = lerp(Color(0xFF101018), fallbackAccent, 0.42f),
            secondary = lerp(Color(0xFF0D111C), fallbackAccent, 0.22f),
            tertiary = Color(0xFF1D1828),
            base = Color(0xFF09090E)
        )
    }
    var colors by remember(fallback) { mutableStateOf(fallback) }

    LaunchedEffect(coverUrl) {
        if (coverUrl.isNullOrBlank()) {
            colors = fallback
            return@LaunchedEffect
        }
        val extracted = withContext(Dispatchers.IO) {
            runCatching {
                val request = ImageRequest.Builder(context)
                    .data(coverUrl)
                    .size(128, 128)
                    .allowHardware(false)
                    .build()
                val result = context.imageLoader.execute(request) as? SuccessResult ?: return@runCatching null
                val bmp: Bitmap = (result.drawable as? BitmapDrawable)?.bitmap ?: return@runCatching null
                val p = Palette.from(bmp).maximumColorCount(12).generate()
                val dom = p.dominantSwatch?.rgb ?: p.darkMutedSwatch?.rgb ?: return@runCatching null
                val vib = p.vibrantSwatch?.rgb ?: p.darkVibrantSwatch?.rgb ?: dom
                val sec = p.darkVibrantSwatch?.rgb ?: p.mutedSwatch?.rgb ?: dom
                val ter = p.lightMutedSwatch?.rgb ?: p.mutedSwatch?.rgb ?: vib
                FluidColorSet(
                    primary = darkenForBackdrop(vib, 0.62f),
                    secondary = darkenForBackdrop(sec, 0.56f),
                    tertiary = darkenForBackdrop(ter, 0.42f),
                    base = darkenForBackdrop(dom, 0.24f)
                )
            }.getOrNull()
        }
        colors = extracted ?: fallback
    }
    return colors
}

/**
 * 全 Android 版本（API 28~35 及卓易通容器）100% 兼容的动态封面流体光晕背景。
 * 借鉴 NeriPlayer 流光氛围与鸿蒙 v0.8.4 深邃视觉：不依赖 API 31+ RenderEffect.blur。
 */
@Composable
fun FluidAmbientBackground(
    coverUrl: String?,
    accent: Color,
    animate: Boolean,
    modifier: Modifier = Modifier
) {
    val target = rememberCoverFluidColors(coverUrl, accent)
    val c1 by animateColorAsState(target.primary, tween(700, easing = FastOutSlowInEasing), label = "fluid1")
    val c2 by animateColorAsState(target.secondary, tween(700, easing = FastOutSlowInEasing), label = "fluid2")
    val c3 by animateColorAsState(target.tertiary, tween(700, easing = FastOutSlowInEasing), label = "fluid3")
    val base by animateColorAsState(target.base, tween(700, easing = FastOutSlowInEasing), label = "fluidBase")

    val phase = if (animate) {
        val infinite = rememberInfiniteTransition(label = "fluidMotion")
        val p by infinite.animateFloat(
            initialValue = 0f,
            targetValue = (Math.PI * 2.0).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 18_000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "fluidPhase"
        )
        p
    } else {
        0.7f
    }

    Box(modifier = modifier.fillMaxSize().background(base)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w < 1f || h < 1f) return@Canvas
            val maxDim = maxOf(w, h).coerceAtLeast(1f)

            // 光斑 1：主色左上/中偏左缓慢呼吸
            val p1 = Offset(
                x = w * (0.28f + 0.14f * sin(phase)),
                y = h * (0.28f + 0.10f * cos(phase * 0.8f))
            )
            val r1 = (maxDim * 0.72f).coerceAtLeast(1f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(c1.copy(alpha = 0.88f), c1.copy(alpha = 0.25f), Color.Transparent),
                    center = p1,
                    radius = r1
                ),
                radius = r1,
                center = p1
            )

            // 光斑 2：辅色右下缓缓游移
            val p2 = Offset(
                x = w * (0.76f + 0.14f * cos(phase * 0.9f)),
                y = h * (0.62f + 0.12f * sin(phase * 1.1f))
            )
            val r2 = (maxDim * 0.78f).coerceAtLeast(1f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(c2.copy(alpha = 0.82f), c2.copy(alpha = 0.22f), Color.Transparent),
                    center = p2,
                    radius = r2
                ),
                radius = r2,
                center = p2
            )

            // 光斑 3：点缀色中上部柔光
            val p3 = Offset(
                x = w * (0.60f - 0.18f * sin(phase * 0.7f)),
                y = h * (0.20f + 0.14f * cos(phase))
            )
            val r3 = (maxDim * 0.58f).coerceAtLeast(1f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(c3.copy(alpha = 0.65f), Color.Transparent),
                    center = p3,
                    radius = r3
                ),
                radius = r3,
                center = p3
            )

            // 暗角梯度，保障前景文字与歌词高对比度
            drawRect(
                brush = Brush.verticalGradient(
                    0f to Color(0x5508080D),
                    0.45f to Color(0x2808080D),
                    0.82f to Color(0x6608080D),
                    1f to Color(0xB807070B)
                )
            )
        }
    }
}

/**
 * 详情页顶部 Hero 封面取色渐变背景（兼容全版本 Android 与卓易通，不依赖 RenderEffect）。
 */
@Composable
fun CoverHeroGradientBackground(
    coverUrl: String?,
    accent: Color,
    fallbackBg: Color,
    modifier: Modifier = Modifier
) {
    val target = rememberCoverFluidColors(coverUrl, accent)
    val c1 by animateColorAsState(target.primary, tween(550), label = "hero1")
    val c2 by animateColorAsState(target.secondary, tween(550), label = "hero2")

    Box(modifier = modifier.background(fallbackBg)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w < 1f || h < 1f) return@Canvas
            val maxDim = maxOf(w, h).coerceAtLeast(1f)
            val rad = (maxDim * 0.65f).coerceAtLeast(1f)
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(c1.copy(alpha = 0.90f), c2.copy(alpha = 0.65f), fallbackBg),
                    start = Offset(0f, 0f),
                    end = Offset((w * 0.9f).coerceAtLeast(1f), h.coerceAtLeast(1f))
                )
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(c1.copy(alpha = 0.55f), Color.Transparent),
                    center = Offset(w * 0.22f, h * 0.28f),
                    radius = rad
                ),
                radius = rad,
                center = Offset(w * 0.22f, h * 0.28f)
            )
            drawRect(
                brush = Brush.verticalGradient(
                    0f to Color(0x20000000),
                    0.60f to Color(0x660B0B0F),
                    1f to fallbackBg
                )
            )
        }
    }
}
