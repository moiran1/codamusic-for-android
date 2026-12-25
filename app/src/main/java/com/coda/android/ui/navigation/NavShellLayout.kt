package com.coda.android.ui.navigation

import com.coda.android.core.model.NavLayoutMode

const val FLOATING_DOCK_MIN_WIDTH_DP = 840
const val WIDE_SIDEBAR_MIN_WIDTH_DP = 720
const val SIDEBAR_WIDTH_DP = 196
const val BOTTOM_BAR_HEIGHT_DP = 56
const val MINI_PLAYER_COMPACT_WIDTH_DP = 420

data class NavShellLayoutState(
    val useWideSidebar: Boolean,
    val useWideFloatingDock: Boolean,
    val showPrimaryNav: Boolean,
    val contentLeftInsetDp: Int,
    val contentBottomInsetDp: Int,
    val miniBottomMarginDp: Int
)

/**
 * 与鸿蒙 v0.8.4 `resolveNavShellLayout` 完全一致的响应式布局计算：
 * - 平板横屏（>= 840dp）默认全宽悬浮双胶囊（左 6 项导航随层级自动隐显）
 * - 经典左侧栏（>= 720dp 且 sidebar 模式）进详情/二级页自动收起
 * - 手机竖屏 / 平板竖屏（< 840dp 悬浮模式）统一回退 56dp 底栏，迷你条外层抬升 64dp，收起底栏回落 16dp
 */
fun resolveNavShellLayout(
    windowWidthDp: Int,
    navLayoutMode: NavLayoutMode,
    hasDetailTarget: Boolean,
    inSubPage: Boolean
): NavShellLayoutState {
    val isWide = windowWidthDp >= WIDE_SIDEBAR_MIN_WIDTH_DP
    val atTopLevel = !hasDetailTarget && !inSubPage
    if (navLayoutMode == NavLayoutMode.SIDEBAR && isWide) {
        return NavShellLayoutState(
            useWideSidebar = true,
            useWideFloatingDock = false,
            showPrimaryNav = atTopLevel,
            contentLeftInsetDp = if (atTopLevel) SIDEBAR_WIDTH_DP else 0,
            contentBottomInsetDp = 0,
            miniBottomMarginDp = 16
        )
    }
    if (navLayoutMode == NavLayoutMode.FLOATING_DOCK && windowWidthDp >= FLOATING_DOCK_MIN_WIDTH_DP) {
        return NavShellLayoutState(
            useWideSidebar = false,
            useWideFloatingDock = true,
            showPrimaryNav = atTopLevel,
            contentLeftInsetDp = 0,
            contentBottomInsetDp = 0,
            miniBottomMarginDp = 16
        )
    }
    return NavShellLayoutState(
        useWideSidebar = false,
        useWideFloatingDock = false,
        showPrimaryNav = atTopLevel,
        contentLeftInsetDp = 0,
        contentBottomInsetDp = if (atTopLevel) BOTTOM_BAR_HEIGHT_DP else 0,
        miniBottomMarginDp = if (atTopLevel) 64 else 16
    )
}
