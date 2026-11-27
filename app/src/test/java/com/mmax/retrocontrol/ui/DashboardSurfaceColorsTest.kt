package com.mmax.retrocontrol.ui

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.expressiveLightColorScheme
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardSurfaceColorsTest {
    private val schemes = listOf(expressiveLightColorScheme(), darkColorScheme())

    @Test
    fun listAndDetailShareThePageBackgroundWhenShownSeparately() {
        for (scheme in schemes) {
            val colors = scheme.dashboardSurfaceColors(showBothPanes = false)
            assertEquals(scheme.surface, colors.list)
            assertEquals(scheme.surface, colors.detail)
            assertEquals(scheme.surfaceContainer, colors.rail)
        }
    }

    @Test
    fun sideBySidePanesGetBrighterFromNavigationToContentInBothThemes() {
        for (scheme in schemes) {
            val colors = scheme.dashboardSurfaceColors(showBothPanes = true)
            assertEquals(scheme.surfaceDim, colors.rail)
            assertEquals(scheme.surfaceContainer, colors.list)
            assertEquals(scheme.surfaceBright, colors.detail)
            assertTrue(colors.rail.luminance() < colors.list.luminance())
            assertTrue(colors.list.luminance() < colors.detail.luminance())
        }
    }
}
