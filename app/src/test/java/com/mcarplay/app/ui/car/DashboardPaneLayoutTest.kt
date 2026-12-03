package com.mcarplay.app.ui.car

import android.view.View
import android.widget.LinearLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class DashboardPaneLayoutTest {
    @Test
    fun representativeNegotiatedResolutionsMatchThreePaneRule() {
        assertEquals(
            DashboardPaneLayout.Companion.PaneSize(564, 670),
            DashboardPaneLayout.threePaneMapSizeForStream(1888, 702),
        )
        assertEquals(DashboardPaneLayout.MAP_AND_MUSIC, DashboardPaneLayout.select(1888, 702, 1184))

        assertEquals(
            DashboardPaneLayout.Companion.PaneSize(539, 1030),
            DashboardPaneLayout.threePaneMapSizeForStream(1920, 1080),
        )
        assertEquals(DashboardPaneLayout.THREE_PANES, DashboardPaneLayout.select(1920, 1080, 783))

        assertEquals(
            DashboardPaneLayout.Companion.PaneSize(861, 1840),
            DashboardPaneLayout.threePaneMapSizeForStream(3072, 1920),
        )
        // 3072x1920 @ 640 dpi has 768 dp width, but negotiated stream dimensions still qualify for three panes.
        assertEquals(DashboardPaneLayout.THREE_PANES, DashboardPaneLayout.select(3072, 1920, 768))

        assertEquals(
            DashboardPaneLayout.Companion.PaneSize(382, 458),
            DashboardPaneLayout.threePaneMapSizeForStream(1280, 480),
        )
        assertEquals(DashboardPaneLayout.MAP_AND_MUSIC, DashboardPaneLayout.select(1280, 480, 1177))

        assertEquals(DashboardPaneLayout.COMPACT, DashboardPaneLayout.select(1024, 600, 751))
        assertEquals(DashboardPaneLayout.COMPACT, DashboardPaneLayout.select(800, 480, 735))
    }

    @Test
    fun threePaneThresholdsEnforceExactBoundaries() {
        // Whole-screen aspect ratio >= 1.5 (map area stays >= 480x800 and >= 1.4 tall)
        assertEquals(
            DashboardPaneLayout.THREE_PANES,
            DashboardPaneLayout.select(2400, 1600, 900, dockWidthPx = 200, gapPx = 20),
        )
        assertEquals(
            DashboardPaneLayout.MAP_AND_MUSIC,
            DashboardPaneLayout.select(2399, 1600, 900, dockWidthPx = 200, gapPx = 20),
        )

        // Map width >= 480 px: content = 1720 - 200 = 1520, (1520 - 80) / 3 = 480; 1719 -> 479
        assertEquals(
            DashboardPaneLayout.THREE_PANES,
            DashboardPaneLayout.select(1720, 1000, 900, dockWidthPx = 200, gapPx = 20),
        )
        assertEquals(
            DashboardPaneLayout.MAP_AND_MUSIC,
            DashboardPaneLayout.select(1719, 1000, 900, dockWidthPx = 200, gapPx = 20),
        )

        // Map height >= 800 px: 840 - 40 = 800; 839 - 40 = 799
        assertEquals(
            DashboardPaneLayout.THREE_PANES,
            DashboardPaneLayout.select(1720, 840, 900, dockWidthPx = 200, gapPx = 20),
        )
        assertEquals(
            DashboardPaneLayout.MAP_AND_MUSIC,
            DashboardPaneLayout.select(1720, 839, 900, dockWidthPx = 200, gapPx = 20),
        )

        // Map height/width ratio >= 1.4: content = 2080 - 200 = 1880 -> width 600; height 840 (880 - 40) = 1.40, 839 < 1.40
        assertEquals(
            DashboardPaneLayout.THREE_PANES,
            DashboardPaneLayout.select(2080, 880, 900, dockWidthPx = 200, gapPx = 20),
        )
        assertEquals(
            DashboardPaneLayout.MAP_AND_MUSIC,
            DashboardPaneLayout.select(2080, 879, 900, dockWidthPx = 200, gapPx = 20),
        )
    }

    @Test
    fun onlyThreePanesPreferPortraitMapEntry() {
        assertFalse(DashboardPaneLayout.COMPACT.preferPortraitMapEntry)
        assertFalse(DashboardPaneLayout.MAP_AND_MUSIC.preferPortraitMapEntry)
        assertTrue(DashboardPaneLayout.THREE_PANES.preferPortraitMapEntry)
    }

    @Test
    fun threePanesUseEqualMeasuredWidthsAndSymmetricGuttersAfterDock() {
        val context = RuntimeEnvironment.getApplication()
        val row = LinearLayout(context)
        val map = View(context)
        val placeholder = View(context)
        val music = View(context)
        DashboardPaneLayout.THREE_PANES.arrange(row, map, 25, { placeholder }, { music })
        measure(row, 1719, 1080)

        assertEquals(3, row.childCount)
        assertSame(map, row.getChildAt(0))
        assertSame(placeholder, row.getChildAt(1))
        assertSame(music, row.getChildAt(2))
        val widths = listOf(map.width, placeholder.width, music.width)
        assertTrue(widths.max() - widths.min() <= 1)
        assertEquals(539, map.width)
        assertEquals(25, map.left)
        assertEquals(25, placeholder.left - map.right)
        assertEquals(25, music.left - placeholder.right)
        assertEquals(25, row.width - music.right)
        assertEquals(listOf(1030, 1030, 1030), listOf(map.height, placeholder.height, music.height))
    }

    @Test
    fun twoPanesKeepExistingRatioAndMusicInsetWithoutCreatingPlaceholder() {
        val context = RuntimeEnvironment.getApplication()
        val row = LinearLayout(context)
        val map = View(context)
        val music = View(context)
        DashboardPaneLayout.MAP_AND_MUSIC.arrange(row, map, 10, { error("Unexpected placeholder") }, { music })
        measure(row, 1200, 480)

        assertEquals(2, row.childCount)
        assertEquals(821, map.width)
        assertEquals(map.right, row.getChildAt(1).left)
        assertEquals(10, music.left)
        assertEquals(10, row.getChildAt(1).width - music.right)
        assertEquals(460, music.height)
    }

    @Test
    fun compactKeepsMusicInsideHomeAndAddsNoSideCards() {
        val context = RuntimeEnvironment.getApplication()
        val row = LinearLayout(context)
        val map = View(context)
        DashboardPaneLayout.COMPACT.arrange(row, map, 10, { error("Unexpected placeholder") }, { error("Unexpected side music") })
        measure(row, 700, 400)

        assertEquals(1, row.childCount)
        assertSame(map, row.getChildAt(0))
        assertEquals(10, map.left)
        assertEquals(680, map.width)
    }

    @Test
    fun dockIconsFillDockContentWidthAndFitWithin440DpHeight() {
        assertTrue(CarDashboardActivity.DOCK_TILE_DP <= CarDashboardActivity.DOCK_TOUCH_WIDTH_DP)
        assertTrue(CarDashboardActivity.DOCK_TILE_DP <= CarDashboardActivity.DOCK_TOUCH_HEIGHT_DP)
        assertTrue(CarDashboardActivity.DOCK_TOUCH_WIDTH_DP <= DashboardPaneLayout.DOCK_WIDTH_DP - 14)

        val glyphSizeDp = CarDashboardActivity.DOCK_TILE_DP - 2 * CarDashboardActivity.DOCK_PLATE_GLYPH_INSET_DP
        assertTrue(glyphSizeDp >= 24)

        val topStatusDp = 91
        val fiveButtonsDp = 5 * (CarDashboardActivity.DOCK_TOUCH_HEIGHT_DP + 6)
        val maxDockHeightDp = 440 - 2 * DashboardPaneLayout.PANE_GAP_DP
        assertTrue(topStatusDp + fiveButtonsDp <= maxDockHeightDp)
    }

    private fun measure(
        row: LinearLayout,
        width: Int,
        height: Int,
    ) {
        row.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        row.layout(0, 0, width, height)
    }
}
