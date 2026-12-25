package com.coda.android.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.coda.android.core.model.AppThemeId

data class CodaPalette(
    val id: AppThemeId,
    val canvasBg: Color,
    val sidebarBg: Color,
    val surfaceBg: Color,
    val surfaceElevated: Color,
    val modalBg: Color,
    val modalScrim: Color,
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
    val danger: Color = Color(0xFFFF453A)
)

fun paletteFor(id: AppThemeId): CodaPalette {
    val accent = when (id) {
        AppThemeId.CORAL -> Color(0xFFFF3B5C)
        AppThemeId.OCEAN -> Color(0xFF3A8DFF)
        AppThemeId.AMETHYST -> Color(0xFFA855F7)
        AppThemeId.EMERALD -> Color(0xFF22C55E)
        AppThemeId.AMBER -> Color(0xFFF59E0B)
        AppThemeId.ROSE -> Color(0xFFF472B6)
    }
    return CodaPalette(
        id = id,
        canvasBg = Color(0xFF0A0A0F),
        sidebarBg = Color(0xFF101018),
        surfaceBg = Color(0xFF15151E),
        surfaceElevated = Color(0xFF1E1E2B),
        modalBg = Color(0xFF161621),
        modalScrim = Color(0xAA000000),
        hairline = Color(0x18FFFFFF),
        hairlineStrong = Color(0x2EFFFFFF),
        textPrimary = Color(0xFFF5F5F7),
        textSecondary = Color(0xFFA4A4B4),
        textMuted = Color(0xFF727282),
        accent = accent,
        accentSoft = accent.copy(alpha = 0.16f),
        accentBorder = accent.copy(alpha = 0.45f)
    )
}

val LocalCodaPalette = staticCompositionLocalOf { paletteFor(AppThemeId.CORAL) }

@Composable
fun CodaTheme(themeId: AppThemeId, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalCodaPalette provides paletteFor(themeId)) {
        content()
    }
}
