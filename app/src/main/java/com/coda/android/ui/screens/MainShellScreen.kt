package com.coda.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coda.android.AppRuntime
import com.coda.android.core.model.DetailRouteTarget
import com.coda.android.core.model.NavTabId
import com.coda.android.ui.components.LoginModal
import com.coda.android.ui.components.MiniPlayerBar
import com.coda.android.ui.components.PlaylistPickerModal
import com.coda.android.ui.components.WebLoginDialog
import com.coda.android.ui.navigation.BOTTOM_BAR_HEIGHT_DP
import com.coda.android.ui.navigation.MINI_PLAYER_COMPACT_WIDTH_DP
import com.coda.android.ui.navigation.SIDEBAR_WIDTH_DP
import com.coda.android.ui.navigation.resolveNavShellLayout
import com.coda.android.ui.theme.LocalCodaPalette

@Composable
fun MainShellScreen(runtime: AppRuntime) {
    val palette = LocalCodaPalette.current
    val navOrder by runtime.navTabOrder.collectAsState()
    val layoutMode by runtime.navLayoutMode.collectAsState()
    val animEnabled by runtime.transitionAnimEnabled.collectAsState()
    val playerUi by runtime.player.uiState.collectAsState()
    val pickerSong by runtime.pickerSong.collectAsState()
    val batchPickerSongs by runtime.batchPickerSongs.collectAsState()
    val localPlaylists by runtime.localPlaylists.collectAsState()
    val webSession by runtime.webSession.collectAsState()
    val showLoginModal by runtime.showLoginModal.collectAsState()

    var activeTab by remember { mutableStateOf(navOrder.firstOrNull() ?: NavTabId.HOME) }
    var inLibrarySub by remember { mutableStateOf(false) }
    var inSettingsSub by remember { mutableStateOf(false) }
    val detailStack = remember { mutableStateListOf<DetailRouteTarget>() }
    var showNowPlaying by remember { mutableStateOf(false) }

    // 提升一级页滚动位置至主壳：切回首页/为你推荐时瞬时恢复原位，零刷新
    val homeListState = rememberLazyListState()
    val forYouListState = rememberLazyListState()

    val inSubPage = (activeTab == NavTabId.LIBRARY && inLibrarySub) || (activeTab == NavTabId.SETTINGS && inSettingsSub)
    val currentDetail = detailStack.lastOrNull()

    BackHandler(enabled = showNowPlaying || detailStack.isNotEmpty() || pickerSong != null || batchPickerSongs.isNotEmpty() || showLoginModal) {
        when {
            showLoginModal -> runtime.dismissLoginModal()
            pickerSong != null || batchPickerSongs.isNotEmpty() -> runtime.closePlaylistPicker()
            showNowPlaying -> showNowPlaying = false
            detailStack.isNotEmpty() -> detailStack.removeAt(detailStack.lastIndex)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(palette.canvasBg)) {
        val widthDp = maxWidth.value.toInt()
        val isWide = widthDp >= 720
        val layout = resolveNavShellLayout(widthDp, layoutMode, currentDetail != null, inSubPage)

        // 底层主壳（隔离导航/详情/悬浮胶囊）
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        start = layout.contentLeftInsetDp.dp,
                        bottom = layout.contentBottomInsetDp.dp
                    )
            ) {
                when (activeTab) {
                    NavTabId.HOME -> HomeScreen(
                        runtime = runtime,
                        listState = homeListState,
                        bottomInsetDp = layout.contentBottomInsetDp,
                        onOpenDetail = { detailStack.add(it) },
                        onGoSettings = {
                            activeTab = NavTabId.SETTINGS
                            detailStack.clear()
                        }
                    )
                    NavTabId.FOR_YOU -> ForYouScreen(
                        runtime = runtime,
                        listState = forYouListState,
                        bottomInsetDp = layout.contentBottomInsetDp,
                        onOpenDetail = { detailStack.add(it) },
                        onGoSettings = {
                            activeTab = NavTabId.SETTINGS
                            detailStack.clear()
                        }
                    )
                    NavTabId.SEARCH -> SearchScreen(
                        runtime = runtime,
                        bottomInsetDp = layout.contentBottomInsetDp,
                        onOpenDetail = { detailStack.add(it) }
                    )
                    NavTabId.LIBRARY -> LibraryScreen(
                        runtime = runtime,
                        bottomInsetDp = layout.contentBottomInsetDp,
                        onSubPageChange = { inLibrarySub = it },
                        onOpenDetail = { detailStack.add(it) },
                        onOpenStats = {
                            activeTab = NavTabId.STATS
                            detailStack.clear()
                        },
                        onOpenSettings = {
                            activeTab = NavTabId.SETTINGS
                            detailStack.clear()
                        }
                    )
                    NavTabId.STATS -> StatsScreen(
                        runtime = runtime,
                        isWideScreen = isWide,
                        bottomInsetDp = layout.contentBottomInsetDp
                    )
                    NavTabId.SETTINGS -> SettingsScreen(
                        runtime = runtime,
                        bottomInsetDp = layout.contentBottomInsetDp,
                        onSubPageChange = { inSettingsSub = it }
                    )
                }
            }

            // 经典左侧边栏（sidebar 模式）
            AnimatedVisibility(
                visible = layout.useWideSidebar && layout.showPrimaryNav,
                enter = if (animEnabled) slideInHorizontally(tween(180)) { -it } else slideInHorizontally(tween(0)) { 0 },
                exit = if (animEnabled) slideOutHorizontally(tween(160)) { -it } else slideOutHorizontally(tween(0)) { 0 },
                modifier = Modifier.align(Alignment.CenterStart)
            ) {
                Column(
                    modifier = Modifier
                        .width(SIDEBAR_WIDTH_DP.dp)
                        .fillMaxHeight()
                        .background(palette.sidebarBg)
                        .border(0.5.dp, palette.hairline)
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 16.dp, start = 6.dp)) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(palette.accent),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Rounded.MusicNote, null, tint = palette.accentTextOn, modifier = Modifier.size(18.dp)) }
                        Spacer(Modifier.width(10.dp))
                        Text("Coda", color = palette.textPrimary, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    }
                    navOrder.forEach { tab ->
                        val active = tab == activeTab
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (active) palette.accentSoft else Color.Transparent)
                                .border(if (active) 0.8.dp else 0.dp, if (active) palette.accentBorder else Color.Transparent, RoundedCornerShape(12.dp))
                                .clickable {
                                    activeTab = tab
                                    detailStack.clear()
                                }
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(tabIcon(tab), null, tint = if (active) palette.accent else palette.textSecondary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(tab.label, color = if (active) palette.textPrimary else palette.textSecondary, fontSize = 14.sp)
                        }
                    }
                }
            }

            // 手机 / 平板竖屏 56dp 底栏（选中态柔和胶囊指示，借鉴 NeriPlayer CleanTabLens）
            if (!layout.useWideSidebar && !layout.useWideFloatingDock && layout.showPrimaryNav) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(palette.glassBg)
                        .border(0.5.dp, palette.hairline)
                        .navigationBarsPadding()
                        .height(BOTTOM_BAR_HEIGHT_DP.dp)
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    navOrder.forEach { tab ->
                        val active = tab == activeTab
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (active) palette.accentSoft else Color.Transparent)
                                .border(if (active) 0.5.dp else 0.dp, if (active) palette.accentBorder else Color.Transparent, RoundedCornerShape(16.dp))
                                .clickable {
                                    activeTab = tab
                                    detailStack.clear()
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(tabIcon(tab), null, tint = if (active) palette.accent else palette.textSecondary, modifier = Modifier.size(19.dp))
                            Spacer(Modifier.height(1.dp))
                            Text(
                                tab.shortLabel,
                                color = if (active) palette.accent else palette.textSecondary,
                                fontSize = 10.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }
            }

            // 统一详情页不透明叠层（在底栏/侧栏之下、主内容之上；无 OPACITY 杜绝模糊重影）
            AnimatedVisibility(
                visible = currentDetail != null,
                enter = if (animEnabled) slideInHorizontally(tween(220)) { it } else slideInHorizontally(tween(0)) { 0 },
                exit = if (animEnabled) slideOutHorizontally(tween(200)) { it } else slideOutHorizontally(tween(0)) { 0 }
            ) {
                if (currentDetail != null) {
                    DetailScreen(
                        target = currentDetail,
                        runtime = runtime,
                        isWideScreen = isWide,
                        bottomInsetDp = layout.contentBottomInsetDp,
                        onOpenDetail = { detailStack.add(it) },
                        onClose = { if (detailStack.isNotEmpty()) detailStack.removeAt(detailStack.lastIndex) }
                    )
                }
            }

            // 宽屏悬浮双胶囊底栏（左导航随层级自动隐显，右固定 420dp 迷你条）
            if (layout.useWideFloatingDock) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (layout.showPrimaryNav) {
                        val dockShape = RoundedCornerShape(30.dp)
                        Row(
                            modifier = Modifier
                                .height(60.dp)
                                .shadow(
                                    elevation = if (palette.isLight) 12.dp else 18.dp,
                                    shape = dockShape,
                                    ambientColor = Color.Black.copy(alpha = if (palette.isLight) 0.14f else 0.7f),
                                    spotColor = Color.Black.copy(alpha = if (palette.isLight) 0.16f else 0.8f)
                                )
                                .clip(dockShape)
                                .background(palette.glassBg)
                                .border(0.7.dp, palette.hairlineStrong, dockShape)
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            navOrder.forEach { tab ->
                                val active = tab == activeTab
                                Column(
                                    modifier = Modifier
                                        .width(60.dp)
                                        .height(46.dp)
                                        .clip(RoundedCornerShape(23.dp))
                                        .background(if (active) palette.accentSoft else Color.Transparent)
                                        .border(if (active) 0.6.dp else 0.dp, if (active) palette.accentBorder else Color.Transparent, RoundedCornerShape(23.dp))
                                        .clickable {
                                            activeTab = tab
                                            detailStack.clear()
                                        },
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Icon(tabIcon(tab), null, tint = if (active) palette.accent else palette.textPrimary.copy(alpha = 0.82f), modifier = Modifier.size(18.dp))
                                    Text(
                                        tab.shortLabel,
                                        color = if (active) palette.accent else palette.textSecondary,
                                        fontSize = 10.sp,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                }
                            }
                        }
                    }

                    MiniPlayerBar(
                        uiState = playerUi,
                        progressFlow = runtime.player.progressState,
                        onTogglePlay = { runtime.player.togglePlayPause() },
                        onNext = { runtime.player.next() },
                        onExpand = { showNowPlaying = true },
                        modifier = Modifier.width(MINI_PLAYER_COMPACT_WIDTH_DP.dp)
                    )
                }
            } else {
                // 手机/平板竖屏 & 经典左侧栏：外层精准抬升 64dp/16dp，与 56dp 底栏零重叠
                MiniPlayerBar(
                    uiState = playerUi,
                    progressFlow = runtime.player.progressState,
                    onTogglePlay = { runtime.player.togglePlayPause() },
                    onNext = { runtime.player.next() },
                    onExpand = { showNowPlaying = true },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(
                            start = layout.contentLeftInsetDp.dp,
                            bottom = layout.miniBottomMarginDp.dp
                        )
                        .fillMaxWidth(0.94f)
                )
            }
        }

        // 上层全屏播放页（100% 不透明，无淡出重影）
        AnimatedVisibility(
            visible = showNowPlaying,
            enter = if (animEnabled) slideInVertically(tween(260)) { it } else slideInVertically(tween(0)) { 0 },
            exit = if (animEnabled) slideOutVertically(tween(220)) { it } else slideOutVertically(tween(0)) { 0 }
        ) {
            NowPlayingSheet(
                runtime = runtime,
                isWideScreen = isWide,
                onOpenArtist = { target ->
                    showNowPlaying = false
                    detailStack.add(target)
                },
                onClose = { showNowPlaying = false }
            )
        }

        pickerSong?.let { s ->
            PlaylistPickerModal(
                title = "添加到本地歌单",
                subtitle = "${s.title} · ${s.artistText}",
                playlists = localPlaylists,
                onPick = { pl ->
                    runtime.addSongToPlaylist(pl.id, s)
                    runtime.closePlaylistPicker()
                },
                onCreateQuick = {
                    val pl = runtime.createLocalPlaylist("新建歌单 ${localPlaylists.size + 1}")
                    runtime.addSongToPlaylist(pl.id, s)
                    runtime.closePlaylistPicker()
                },
                onDismiss = { runtime.closePlaylistPicker() }
            )
        }

        if (batchPickerSongs.isNotEmpty()) {
            PlaylistPickerModal(
                title = "批量添加到本地歌单",
                subtitle = "已选 ${batchPickerSongs.size} 首歌曲",
                playlists = localPlaylists,
                onPick = { pl ->
                    runtime.addSongsToPlaylist(pl.id, batchPickerSongs)
                    runtime.closePlaylistPicker()
                },
                onCreateQuick = {
                    val pl = runtime.createLocalPlaylist("新建歌单 ${localPlaylists.size + 1}")
                    runtime.addSongsToPlaylist(pl.id, batchPickerSongs)
                    runtime.closePlaylistPicker()
                },
                onDismiss = { runtime.closePlaylistPicker() }
            )
        }

        if (showLoginModal) {
            LoginModal(
                runtime = runtime,
                initialProvider = runtime.loginInitialProvider,
                onDismiss = { runtime.dismissLoginModal() }
            )
        }

        webSession?.let { session ->
            WebLoginDialog(
                session = session,
                onDismiss = { runtime.dismissWebSession() }
            )
        }
    }
}

private fun tabIcon(id: NavTabId): ImageVector = when (id) {
    NavTabId.HOME -> Icons.Rounded.Home
    NavTabId.FOR_YOU -> Icons.Rounded.AutoAwesome
    NavTabId.SEARCH -> Icons.Rounded.Search
    NavTabId.LIBRARY -> Icons.Rounded.LibraryMusic
    NavTabId.STATS -> Icons.Rounded.BarChart
    NavTabId.SETTINGS -> Icons.Rounded.Settings
}
