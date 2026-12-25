package com.coda.android

import com.coda.android.core.model.NavLayoutMode
import com.coda.android.ui.navigation.resolveNavShellLayout
import org.junit.Assert.assertEquals
import org.junit.Test

class NavShellLayoutTest {
    @Test
    fun wideFloatingDock_showsAndHidesNavWithHierarchy() {
        val top = resolveNavShellLayout(1200, NavLayoutMode.FLOATING_DOCK, hasDetailTarget = false, inSubPage = false)
        assertEquals(true, top.useWideFloatingDock)
        assertEquals(false, top.useWideSidebar)
        assertEquals(true, top.showPrimaryNav)

        val detail = resolveNavShellLayout(1200, NavLayoutMode.FLOATING_DOCK, hasDetailTarget = true, inSubPage = false)
        assertEquals(true, detail.useWideFloatingDock)
        assertEquals(false, detail.showPrimaryNav)

        val sub = resolveNavShellLayout(1200, NavLayoutMode.FLOATING_DOCK, hasDetailTarget = false, inSubPage = true)
        assertEquals(false, sub.showPrimaryNav)
    }

    @Test
    fun wideSidebar_collapsesInDetailOrSubPage() {
        val top = resolveNavShellLayout(1080, NavLayoutMode.SIDEBAR, hasDetailTarget = false, inSubPage = false)
        assertEquals(true, top.useWideSidebar)
        assertEquals(196, top.contentLeftInsetDp)
        assertEquals(true, top.showPrimaryNav)

        val detail = resolveNavShellLayout(1080, NavLayoutMode.SIDEBAR, hasDetailTarget = true, inSubPage = false)
        assertEquals(0, detail.contentLeftInsetDp)
        assertEquals(false, detail.showPrimaryNav)
    }

    @Test
    fun tabletPortraitAndPhone_avoidsBottomBarOverlap() {
        for (width in listOf(780, 420)) {
            val top = resolveNavShellLayout(width, NavLayoutMode.FLOATING_DOCK, hasDetailTarget = false, inSubPage = false)
            assertEquals(false, top.useWideFloatingDock)
            assertEquals(true, top.showPrimaryNav)
            assertEquals(56, top.contentBottomInsetDp)
            assertEquals(64, top.miniBottomMarginDp)

            val sub = resolveNavShellLayout(width, NavLayoutMode.FLOATING_DOCK, hasDetailTarget = false, inSubPage = true)
            assertEquals(false, sub.showPrimaryNav)
            assertEquals(0, sub.contentBottomInsetDp)
            assertEquals(16, sub.miniBottomMarginDp)
        }
    }
}
