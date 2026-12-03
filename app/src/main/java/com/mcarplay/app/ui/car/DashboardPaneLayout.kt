package com.mcarplay.app.ui.car

import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout

internal enum class DashboardPaneLayout(
    val hasSideMusic: Boolean,
    val preferPortraitMapEntry: Boolean,
) {
    COMPACT(hasSideMusic = false, preferPortraitMapEntry = false),
    MAP_AND_MUSIC(hasSideMusic = true, preferPortraitMapEntry = false),
    THREE_PANES(hasSideMusic = true, preferPortraitMapEntry = true),
    ;

    fun arrange(
        row: LinearLayout,
        mapArea: View,
        gap: Int,
        createCenterPlaceholder: () -> View,
        createMusic: () -> View,
    ) {
        row.orientation = LinearLayout.HORIZONTAL
        if (this == THREE_PANES) {
            listOf(mapArea, createCenterPlaceholder(), createMusic()).forEachIndexed { index, pane ->
                row.addView(
                    pane,
                    LinearLayout.LayoutParams(0, -1, 1f).apply {
                        setMargins(gap, gap, if (index == 2) gap else 0, gap)
                    },
                )
            }
        } else {
            // Retain the existing compact and 69%/31% layouts and insets.
            row.addView(
                mapArea,
                LinearLayout.LayoutParams(0, -1, if (hasSideMusic) 0.69f else 1f).apply {
                    setMargins(gap, gap, if (hasSideMusic) 0 else gap, gap)
                },
            )
            if (hasSideMusic) {
                val holder =
                    FrameLayout(row.context).apply {
                        setPadding(gap, gap, gap, gap)
                        addView(createMusic(), FrameLayout.LayoutParams(-1, -1))
                    }
                row.addView(holder, LinearLayout.LayoutParams(0, -1, 0.31f))
            }
        }
    }

    companion object {
        const val DOCK_WIDTH_DP = 76
        const val DOCK_START_MARGIN_DP = 6
        const val PANE_GAP_DP = 10
        private const val COMPACT_MAX_WIDTH_DP = 780
        private const val MIN_THREE_PANE_MAP_WIDTH_PX = 480
        private const val MIN_THREE_PANE_MAP_HEIGHT_PX = 800

        data class PaneSize(
            val widthPx: Int,
            val heightPx: Int,
        )

        fun threePaneMapSize(
            streamWidth: Int,
            streamHeight: Int,
            dockWidthPx: Int,
            gapPx: Int,
        ): PaneSize {
            val contentWidth = (streamWidth - dockWidthPx).coerceAtLeast(0)
            val mapWidth = ((contentWidth - 4 * gapPx) / 3).coerceAtLeast(0)
            val mapHeight = (streamHeight - 2 * gapPx).coerceAtLeast(0)
            return PaneSize(mapWidth, mapHeight)
        }

        fun threePaneMapSizeForStream(
            streamWidth: Int,
            streamHeight: Int,
        ): PaneSize {
            val (dockWidthPx, gapPx) = streamInsetsPx(streamWidth, streamHeight)
            return threePaneMapSize(streamWidth, streamHeight, dockWidthPx, gapPx)
        }

        fun select(
            streamWidth: Int,
            streamHeight: Int,
            availableWidthDp: Int,
            dockWidthPx: Int,
            gapPx: Int,
        ): DashboardPaneLayout =
            when {
                // Check negotiated stream three-pane eligibility first so high-DPI streams like 3072x1920 (@640 dpi -> 768 dp) are not treated as compact.
                fitsThreePanes(streamWidth, streamHeight, dockWidthPx, gapPx) -> THREE_PANES
                // A 16:9 dashboard with a 440 dp short edge is about 782 dp wide.
                availableWidthDp < COMPACT_MAX_WIDTH_DP -> COMPACT
                else -> MAP_AND_MUSIC
            }

        fun select(
            streamWidth: Int,
            streamHeight: Int,
            availableWidthDp: Int,
        ): DashboardPaneLayout {
            val (dockWidthPx, gapPx) = streamInsetsPx(streamWidth, streamHeight)
            return select(streamWidth, streamHeight, availableWidthDp, dockWidthPx, gapPx)
        }

        private fun streamInsetsPx(
            streamWidth: Int,
            streamHeight: Int,
        ): Pair<Int, Int> {
            val density = dashboardDisplayDpi(streamWidth, streamHeight) / 160f

            fun dpPx(value: Int): Int = (value * density + 0.5f).toInt()
            val dockWidthPx = dpPx(DOCK_WIDTH_DP) + dpPx(DOCK_START_MARGIN_DP)
            val gapPx = dpPx(PANE_GAP_DP)
            return dockWidthPx to gapPx
        }

        private fun fitsThreePanes(
            streamWidth: Int,
            streamHeight: Int,
            dockWidthPx: Int,
            gapPx: Int,
        ): Boolean {
            if (streamWidth <= 0 || streamHeight <= 0) return false
            // Whole-screen aspect ratio >= 1.5
            if (streamWidth.toLong() * 2L < streamHeight.toLong() * 3L) return false
            val map = threePaneMapSize(streamWidth, streamHeight, dockWidthPx, gapPx)
            // Map pane >= 480x800 px and height/width ratio >= 1.4
            return map.widthPx >= MIN_THREE_PANE_MAP_WIDTH_PX &&
                map.heightPx >= MIN_THREE_PANE_MAP_HEIGHT_PX &&
                map.heightPx.toLong() * 5L >= map.widthPx.toLong() * 7L
        }
    }
}
