package com.mcarplay.app.ui.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardMapLaunchTest {
    @Test
    fun amapAndBaiduUseCarLandscapeFirstInDualPaneAndStandardFirstInThreePane() {
        val maps =
            listOf(
                "com.autonavi.minimap" to "com.autonavi.minimap/com.autonavi.map.activity.SplashActivity",
                "com.baidu.BaiduMap" to "com.baidu.BaiduMap/com.baidu.baidumaps.WelcomeScreen",
            )
        maps.forEach { (pkg, component) ->
            val dualPane =
                dashboardAppLaunchAttempts(
                    packageName = pkg,
                    flattenedComponent = component,
                    displayId = 205,
                    preferPortraitMapEntry = false,
                )
            assertEquals(listOf(DashboardAppEntryKind.CAR_LANDSCAPE, DashboardAppEntryKind.STANDARD), dualPane.map { it.kind })
            assertTrue(dualPane[0].command.contains("com.ucar.intent.action.UCAR"))
            assertTrue(dualPane[0].command.contains("--ez isUCarNaviUseVerticalScreenLayout false"))
            assertEquals("am start --display 205 -n '$component'", dualPane[1].command)

            val threePane =
                dashboardAppLaunchAttempts(
                    packageName = pkg,
                    flattenedComponent = component,
                    displayId = 205,
                    preferPortraitMapEntry = true,
                )
            assertEquals(listOf(DashboardAppEntryKind.STANDARD, DashboardAppEntryKind.CAR_LANDSCAPE), threePane.map { it.kind })
            assertEquals("am start --display 205 -n '$component'", threePane[0].command)
            assertTrue(threePane[1].command.contains("com.ucar.intent.action.UCAR"))
        }
    }

    @Test
    fun googleMapsAndWazeAlwaysUseStandardEntry() {
        val maps =
            listOf(
                "com.google.android.apps.maps" to "com.google.android.apps.maps/com.google.android.maps.MapsActivity",
                "com.waze" to "com.waze/com.waze.FreeMapAppActivity",
            )
        maps.forEach { (pkg, component) ->
            listOf(false, true).forEach { preferPortrait ->
                val attempts =
                    dashboardAppLaunchAttempts(
                        packageName = pkg,
                        flattenedComponent = component,
                        displayId = 310,
                        preferPortraitMapEntry = preferPortrait,
                    )
                assertEquals(
                    listOf(
                        DashboardAppLaunchAttempt(
                            DashboardAppEntryKind.STANDARD,
                            "am start --display 310 -n '$component'",
                        ),
                    ),
                    attempts,
                )
            }
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidComponentIsRejected() {
        dashboardAppLaunchAttempts(
            packageName = "com.autonavi.minimap",
            flattenedComponent = "com.autonavi.minimap/.Main;rm -rf /",
            displayId = 100,
            preferPortraitMapEntry = true,
        )
    }

    @Test
    fun acceptedStartWithNoVisibleMapFallsBackToNextEntry() {
        val attempts = threePaneAmapAttempts()
        val started = mutableListOf<DashboardAppLaunchAttempt>()
        val verifications = mutableListOf<(Boolean) -> Unit>()
        val results = mutableListOf<Boolean>()
        runDashboardAppLaunchAttempts(
            attempts = attempts,
            isCurrent = { true },
            start = { started.add(it) },
            verify = { verifications.add(it) },
            completed = { results.add(it) },
        )
        assertEquals(attempts.take(1), started)
        assertTrue(results.isEmpty())
        verifications.single()(false)
        assertEquals(attempts, started)
        verifications.last()(true)
        assertEquals(listOf(true), results)
    }

    @Test
    fun obsoleteLaunchCannotStartFallbackAfterVerification() {
        var current = true
        val started = mutableListOf<DashboardAppLaunchAttempt>()
        val verifications = mutableListOf<(Boolean) -> Unit>()
        val results = mutableListOf<Boolean>()
        val attempts = threePaneAmapAttempts()
        runDashboardAppLaunchAttempts(
            attempts = attempts,
            isCurrent = { current },
            start = { started.add(it) },
            verify = { verifications.add(it) },
            completed = { results.add(it) },
        )
        current = false
        verifications.single()(false)
        assertEquals(attempts.take(1), started)
        assertEquals(listOf(false), results)
    }

    @Test
    fun rejectedStartDoesNotVerifyOrRetryPastLastEntry() {
        val attempts = threePaneAmapAttempts()
        val started = mutableListOf<DashboardAppLaunchAttempt>()
        val results = mutableListOf<Boolean>()
        runDashboardAppLaunchAttempts(
            attempts = attempts,
            isCurrent = { true },
            start = {
                started.add(it)
                false
            },
            verify = { error("A rejected start cannot be verified") },
            completed = { results.add(it) },
        )
        assertEquals(attempts, started)
        assertEquals(listOf(false), results)
    }

    private fun threePaneAmapAttempts() =
        dashboardAppLaunchAttempts(
            packageName = "com.autonavi.minimap",
            flattenedComponent = "com.autonavi.minimap/.Main",
            displayId = 205,
            preferPortraitMapEntry = true,
        )
}
