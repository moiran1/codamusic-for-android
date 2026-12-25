package com.coda.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.coda.android.core.model.AppThemeId

data class CodaPalette(
    val id: AppThemeId,
    val isLight: Boolean,
    val canvasBg: Color,
    val sidebarBg: Color,
    val surfaceBg: Color,
    val surfaceElevated: Color,
    val modalBg: Color,
    val modalScrim: Color,
    val glassBg: Color,
    val glassLightBg: Color,
    val hairline: Color,
    val hairlineStrong: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val accentSoft: Color,
    val accentBorder: Color,
    val accentTextOn: Color = Color.White,
    val success: Color = Color(0xFF30D158),
    val warning: Color = Color(0xFFFF9F0A),
    val danger: Color = Color(0xFFFF453A)
)

fun paletteFor(id: AppThemeId): CodaPalette {
    if (id == AppThemeId.DAYLIGHT) {
        val accent = Color(0xFFFA2D48)
        return CodaPalette(
            id = id,
            isLight = true,
            canvasBg = Color(0xFFF4F5F8),
            sidebarBg = Color(0xFFEAECEF),
            surfaceBg = Color(0xFFFFFFFF),
            surfaceElevated = Color(0xFFECEEF3),
            modalBg = Color(0xF5FFFFFF),
            modalScrim = Color(0x80000000),
            glassBg = Color(0xEBFFFFFF),
            glassLightBg = Color(0x12000000),
            hairline = Color(0x14000000),
            hairlineStrong = Color(0x24000000),
            textPrimary = Color(0xFF14141A),
            textSecondary = Color(0xFF5A5A6B),
            textMuted = Color(0xFF88889A),
            accent = accent,
            accentSoft = Color(0x1AFA2D48),
            accentBorder = Color(0x4DFA2D48),
            accentTextOn = Color.White,
            success = Color(0xFF22A84A),
            warning = Color(0xFFD97706),
            danger = Color(0xFFDC2626)
        )
    }

    val (accent, accentSoft, accentBorder, accentTextOn) = when (id) {
        AppThemeId.MONO -> Quad(
            Color(0xFFF2F2F7),
            Color(0x24FFFFFF),
            Color(0x55FFFFFF),
            Color(0xFF111116)
        )
        AppThemeId.GLACIER -> Quad(
            Color(0xFF38BDF8),
            Color(0x2838BDF8),
            Color(0x6638BDF8),
            Color(0xFF0B1218)
        )
        AppThemeId.VIOLET -> Quad(
            Color(0xFFA855F7),
            Color(0x2BA855F7),
            Color(0x66A855F7),
            Color.White
        )
        AppThemeId.EMERALD -> Quad(
            Color(0xFF22C55E),
            Color(0x2922C55E),
            Color(0x6622C55E),
            Color(0xFF08150D)
        )
        else -> Quad(
            Color(0xFFFA2D48),
            Color(0x2EFA2D48),
            Color(0x66FA2D48),
            Color.White
        )
    }
    return CodaPalette(
        id = id,
        isLight = false,
        canvasBg = Color(0xFF0B0B0F),
        sidebarBg = Color(0xFF111118),
        surfaceBg = Color(0xFF16161F),
        surfaceElevated = Color(0xFF1E1E2A),
        modalBg = Color(0xF216161F),
        modalScrim = Color(0xA8000000),
        glassBg = Color(0xE0181822),
        glassLightBg = Color(0x1EFFFFFF),
        hairline = Color(0x18FFFFFF),
        hairlineStrong = Color(0x2AFFFFFF),
        textPrimary = Color(0xFFF5F5F7),
        textSecondary = Color(0xFF9A9AA8),
        textMuted = Color(0xFF6C6C7A),
        accent = accent,
        accentSoft = accentSoft,
        accentBorder = accentBorder,
        accentTextOn = accentTextOn,
        success = Color(0xFF30D158),
        warning = Color(0xFFFF9F0A),
        danger = Color(0xFFFF453A)
    )
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

val LocalCodaPalette = staticCompositionLocalOf { paletteFor(AppThemeId.CORAL) }

@Composable
fun CodaTheme(themeId: AppThemeId, content: @Composable () -> Unit) {
    val palette = paletteFor(themeId)
    val colorScheme = if (palette.isLight) {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = palette.accentTextOn,
            secondary = palette.accent,
            onSecondary = palette.accentTextOn,
            background = palette.canvasBg,
            onBackground = palette.textPrimary,
            surface = palette.surfaceBg,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.hairlineStrong,
            error = palette.danger
        )
    } else {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = palette.accentTextOn,
            secondary = palette.accent,
            onSecondary = palette.accentTextOn,
            background = palette.canvasBg,
            onBackground = palette.textPrimary,
            surface = palette.surfaceBg,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.hairlineStrong,
            error = palette.danger
        )
    }
    CompositionLocalProvider(LocalCodaPalette provides palette) {
        MaterialTheme(colorScheme = colorScheme, content = content)
    }
}
