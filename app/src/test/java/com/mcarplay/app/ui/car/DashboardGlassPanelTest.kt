package com.mcarplay.app.ui.car

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class DashboardGlassPanelTest {
    @Test
    fun panelSizeScalesCleanlyAcrossCarDisplayDimensions() {
        val fullHd = dashboardPanelSize(containerWidthPx = 1920, containerHeightPx = 1080, density = 2.45f)
        assertEquals((360 * 2.45f + 0.5f).toInt(), fullHd.widthPx)
        assertEquals(1080 - (32 * 2.45f + 0.5f).toInt(), fullHd.maxHeightPx)

        val oraTwoPane = dashboardPanelSize(containerWidthPx = 1888, containerHeightPx = 702, density = 1.59f)
        assertEquals((360 * 1.59f + 0.5f).toInt(), oraTwoPane.widthPx)
        assertTrue(oraTwoPane.maxHeightPx < 702)

        val compact = dashboardPanelSize(containerWidthPx = 600, containerHeightPx = 480, density = 1.0f)
        assertEquals(336, compact.widthPx)
        assertEquals(448, compact.maxHeightPx)
    }

    @Test
    fun glassPanelRendersOptionsInvokesSelectionAndDismissesOnScrimAndClose() {
        val context = RuntimeEnvironment.getApplication()
        val root = FrameLayout(context)
        val backdrop =
            DashboardGlassBackdrop(context) { dark ->
                Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888).apply {
                    eraseColor(if (dark) 0xff1b2c3d.toInt() else 0xffcfdded.toInt())
                }
            }
        backdrop.attach(root)

        val options =
            listOf(
                DashboardPanelOption(label = "Switch map", hasChevron = true) {},
                DashboardPanelOption(label = "Otter", selected = true) {},
                DashboardPanelOption(label = "Huajuan Cat") {},
            )

        listOf(false, true).forEach { dark ->
            var dismissCount = 0
            val clicked = mutableListOf<DashboardPanelOption>()
            val panel =
                createDashboardGlassPanel(
                    context = context,
                    heading = "Settings",
                    closeDescription = "Close",
                    options = options,
                    palette = if (dark) DashboardPalette.DARK else DashboardPalette.LIGHT,
                    dark = dark,
                    backdrop = backdrop,
                    containerWidthPx = 1280,
                    containerHeightPx = 720,
                    onDismiss = { dismissCount++ },
                    onOptionClick = { clicked += it },
                    onInvalidateSubtree = {},
                )

            root.removeAllViews()
            root.addView(panel, FrameLayout.LayoutParams(1280, 720))
            root.measure(
                View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, 1280, 720)
            root.draw(Canvas())

            // Clicking outside scrim dismisses.
            panel.performClick()
            assertEquals(1, dismissCount)

            // Clicking close button dismisses.
            val closeButton = findByContentDescription(panel, "Close")
            assertNotNull(closeButton)
            closeButton!!.performClick()
            assertEquals(2, dismissCount)

            // Clicking option row notifies selection callback.
            val selectedRow = findByContentDescription(panel, "Huajuan Cat")
            assertNotNull(selectedRow)
            selectedRow!!.performClick()
            assertEquals(listOf("Huajuan Cat"), clicked.map { it.label })
        }

        backdrop.release()
    }

    private fun findByContentDescription(
        root: View,
        description: String,
    ): View? {
        if (root.contentDescription?.toString() == description) return root
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) {
                findByContentDescription(root.getChildAt(index), description)?.let { return it }
            }
        }
        return null
    }
}
